package com.nexus.prm.data.roster

import com.nexus.prm.data.LocalDirectoryRepository
import com.nexus.prm.data.LocalStorageCrypto
import com.nexus.prm.data.OptionalFeatureState
import com.nexus.prm.data.OptionalFeatureStore
import com.nexus.prm.data.PersonProfile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OptionalRosterAndUtilitiesTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun newRepo(): LocalDirectoryRepository =
    LocalDirectoryRepository(
      filesDir = tempFolder.newFolder(),
      crypto = object : LocalStorageCrypto {
        override fun encrypt(plaintext: ByteArray) = plaintext
        override fun decrypt(ciphertext: ByteArray) = ciphertext
      },
    )

  private class InMemoryOptionalFeatureStore(
    initial: OptionalFeatureState = OptionalFeatureState(),
  ) : OptionalFeatureStore {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<OptionalFeatureState> = _state.asStateFlow()
    override fun setFeatureEnabled(feature: com.nexus.prm.data.OptionalFeature, enabled: Boolean) {
      val cur = _state.value
      _state.value = when (feature) {
        com.nexus.prm.data.OptionalFeature.ROSTER_IMPORT -> cur.copy(rosterImportEnabled = enabled)
        com.nexus.prm.data.OptionalFeature.CSV_DIRECTORY_CREATOR -> cur.copy(csvDirectoryCreatorEnabled = enabled)
        com.nexus.prm.data.OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT -> cur.copy(androidContactsBulkExportEnabled = enabled)
        com.nexus.prm.data.OptionalFeature.ADVANCED_DATA_MANAGEMENT -> cur.copy(advancedDataManagementEnabled = enabled)
        com.nexus.prm.data.OptionalFeature.DEVELOPER_DIAGNOSTICS -> cur.copy(developerDiagnosticsEnabled = enabled)
      }
    }
    override fun disableAll() {
      _state.value = OptionalFeatureState()
    }
  }

  // ==================== 1. FEATURE AVAILABILITY ====================

  @Test
  fun optionalFeature_disabledByDefault_togglesCleanly_andNeverDeletesExistingData() = runTest {
    val store = InMemoryOptionalFeatureStore()
    // Disabled by default on fresh install / upgrade with no saved preference
    assertFalse(store.state.value.rosterImportEnabled)

    val repo = newRepo()
    val saved = repo.saveProfile(
      PersonProfile(
        id = "officer-1",
        name = "Existing Officer",
        phone = "9876543210",
        service = "IAS",
        serviceBatch = "2026",
        otherDetails = "Foundation Course: 101st Foundation Course\nUPSC 2025 Rank 143",
      ),
      pendingPhotoBytes = byteArrayOf(1, 2, 3, 4),
    )

    store.setRosterImportEnabled(true)
    assertTrue(store.state.value.rosterImportEnabled)

    store.setRosterImportEnabled(false)
    assertFalse(store.state.value.rosterImportEnabled)

    // Existing imported data, photo, and rank remain completely intact
    val afterDisable = repo.getProfile(saved.id)!!
    assertEquals("Existing Officer", afterDisable.name)
    assertEquals(saved.photoFileName, afterDisable.photoFileName)
    assertTrue(afterDisable.otherDetails.contains("UPSC 2025 Rank 143"))
  }

  // ==================== 2. TEMPLATES & AI PROMPT ====================

  @Test
  fun templates_jsonTemplate_csvTemplate_sampleZip_andAiPrompt() {
    val tempDir = tempFolder.newFolder()

    // 1. JSON template parses cleanly through authoritative parser
    val jsonText = RosterTemplatesAndSamples.buildJsonTemplate()
    val jsonReport = RosterStandaloneValidator.validateStream(
      input = ByteArrayInputStream(jsonText.toByteArray(StandardCharsets.UTF_8)),
      sourceFileName = RosterTemplatesAndSamples.JSON_TEMPLATE_FILENAME,
      tempParentDir = tempDir,
      imageValidator = { file -> RosterArchiveParser.hasValidImageHeader(file) },
    )
    assertTrue(jsonReport.errors.isEmpty())
    assertEquals(1, jsonReport.schemaVersion)
    assertEquals(1, jsonReport.validContacts)
    assertEquals(1, jsonReport.rankEntriesCount)

    // 2. CSV template parses cleanly through CsvToZipCreator
    val csvText = RosterTemplatesAndSamples.buildCsvTemplate()
    val csvDraft = RosterCsvToZipCreator.buildDraft(csvText)
    assertNull(csvDraft.fatalError)
    assertEquals(2, csvDraft.contacts.size)
    assertEquals(2, csvDraft.contacts[0].contact.phones.size)
    assertEquals(2, csvDraft.contacts[1].contact.emails.size)
    assertTrue(csvDraft.contacts[0].contact.otherDetails.orEmpty().contains("UPSC 2025 Rank 143"))

    // 3. Sample ZIP passes validation & resolves all 3 synthetic photos
    val zipOut = ByteArrayOutputStream()
    RosterTemplatesAndSamples.writeSampleZip(zipOut)
    val zipReport = RosterStandaloneValidator.validateStream(
      input = ByteArrayInputStream(zipOut.toByteArray()),
      sourceFileName = RosterTemplatesAndSamples.SAMPLE_ZIP_FILENAME,
      tempParentDir = tempDir,
      imageValidator = { file -> RosterArchiveParser.hasValidImageHeader(file) },
    )
    assertTrue(zipReport.errors.isEmpty())
    assertEquals(5, zipReport.totalContacts)
    assertEquals(5, zipReport.validContacts)
    assertEquals(3, zipReport.availablePhotos)
    assertEquals(0, zipReport.missingPhotos)
    assertEquals(0, zipReport.corruptPhotos)
    assertEquals(1, zipReport.rankEntriesCount)

    // 4. AI prompt includes user preferences and omits disabled sections cleanly
    val customPrompt = RosterAiPromptGenerator.generatePrompt(
      AiPromptOptions(
        serviceBatch = "2027",
        fcBatch = "102nd Foundation Course",
        examinationYear = "2026",
        defaultCategory = "Fellow Officer",
        defaultOrganisation = "LBSNAA",
        commonTags = "LBSNAA, 102nd FC",
        includePhotographs = false,
        includeExamRank = true,
      ),
    )
    assertTrue(customPrompt.contains("Service batch: 2027"))
    assertTrue(customPrompt.contains("Examination year: 2026"))
    assertTrue(customPrompt.contains("Include photographs: NO"))
    assertTrue(customPrompt.contains("Include examination rank: YES"))
    assertFalse(customPrompt.contains("### Photograph extraction"))

    // Empty preferences do not invent defaults
    val emptyPrompt = RosterAiPromptGenerator.generatePrompt(AiPromptOptions(includePhotographs = true, includeExamRank = false))
    assertTrue(emptyPrompt.contains("Service batch: None (leave blank if not in document)"))
    assertTrue(emptyPrompt.contains("Include examination rank: NO"))
    assertFalse(emptyPrompt.contains("Examination year:"))
  }

  // ==================== 3. CSV-TO-ROSTER CREATION & ROUND TRIP ====================

  @Test
  fun csvToZip_handlesMultiValuesUnicodeQuotedPhotosRankConflicts_andFullImportRoundTrip() = runTest {
    val validJpeg = RosterTemplatesAndSamples.generateSyntheticJpegBytes(40, 80, 120)
    val validPng = RosterTemplatesAndSamples.generateSolidPngBytes(32, 32, 90, 60, 140)

    val csv = """
      name,phone,email,service,service_batch,cadre,fc_batch,designation,organisation,category,tags,training_group,other_details,photo_filename,upsc_rank,examination_year
      "राहुल कुमार","9876500001;+91 98765 00002","rahul@example.org;rahul.alt@example.org","IAS","2026","Bihar","101st FC","Officer Trainee","LBSNAA, Mussoorie","Fellow Officer","LBSNAA;Batch26","Group A","Line 1, with comma","rahul.jpg","143","2025"
      "Meera Nair","9876500003","","IPS","2026","","","","","","","Group B","UPSC 2025 Rank 55","missing.jpg","55","2025"
      "Conflict Rank","9876500004","","IFS","2026","","","","","","","Group C","UPSC 2025 Rank 10","dup.png","99","2025"
      "No Exam Year","9876500005","","IAS","2026","","","","","","","","","valid.png","12",""
    """.trimIndent()

    val photoSources = listOf(
      CsvPhotoSource("rahul.jpg") { validJpeg },
      CsvPhotoSource("dup.png") { validPng },
      CsvPhotoSource("dup.png") { validPng },
      CsvPhotoSource("valid.png") { validPng },
      CsvPhotoSource("unused.jpg") { validJpeg },
    )

    val draft = RosterCsvToZipCreator.buildDraft(csvText = csv, photoSources = photoSources)
    assertNull(draft.fatalError)
    assertEquals(4, draft.contacts.size)

    // Row 1: Unicode, multiple phones & emails, embedded comma in organisation, matched photo, generated rank
    val r1 = draft.contacts[0]
    assertEquals("राहुल कुमार", r1.contact.name)
    assertEquals(listOf("9876500001", "+91 98765 00002"), r1.contact.phones)
    assertEquals(listOf("rahul@example.org", "rahul.alt@example.org"), r1.contact.emails)
    assertEquals("LBSNAA, Mussoorie", r1.contact.organisation)
    assertEquals("photos/0001.jpg", r1.archivePhotoPath)
    assertTrue(r1.contact.otherDetails.orEmpty().contains("UPSC 2025 Rank 143"))

    // Row 2: Identical existing rank preserved without duplication, missing photo reported without invalidating row
    val r2 = draft.contacts[1]
    assertEquals("UPSC 2025 Rank 55", r2.contact.otherDetails)
    assertNull(r2.archivePhotoPath)
    assertTrue("missing.jpg" in draft.missingPhotoFiles)

    // Row 3: Conflicting rank flagged, duplicate photo filename skipped & reported
    val r3 = draft.contacts[2]
    assertEquals(1, draft.rankConflictRows.size)
    assertTrue("dup.png" in draft.duplicatePhotoFilenames)
    assertNull(r3.archivePhotoPath)

    // Row 4: Rank NOT generated when examination_year is missing (never derived from service_batch)
    val r4 = draft.contacts[3]
    assertNull(r4.contact.otherDetails)
    assertEquals("photos/0002.png", r4.archivePhotoPath)

    // Unreferenced photo reported
    assertTrue("unused.jpg" in draft.unreferencedPhotos)

    // Full CSV -> ZIP -> RosterArchiveParser -> RosterImportEngine -> DirectoryRepository round trip
    val zipOut = ByteArrayOutputStream()
    val validatedCount = RosterCsvToZipCreator.writeAndValidateZip(
      draft = draft,
      outputStream = zipOut,
      tempValidationDir = tempFolder.newFolder(),
      imageValidator = { file -> RosterArchiveParser.hasValidImageHeader(file) },
    )
    assertEquals(4, validatedCount)

    val repo = newRepo()
    val parsed = RosterArchiveParser.parseStream(
      input = ByteArrayInputStream(zipOut.toByteArray()),
      sourceFileName = "roundtrip.zip",
      tempParentDir = tempFolder.newFolder(),
      imageValidator = { file -> RosterArchiveParser.hasValidImageHeader(file) },
    )
    try {
      val preview = RosterImportEngine.buildPreview(parsed.contacts, repo.profiles.value, RosterBulkOptions())
      assertEquals(4, preview.size)
      assertTrue(preview.all { it.classification == RosterContactClassification.NEW })
      val ops = RosterImportEngine.buildCommitOperations(
        previewItems = preview,
        latestProfiles = repo.profiles.value,
        bulkOptions = RosterBulkOptions(),
      )
      assertEquals(4, ops.size)
      for (op in ops) {
        val bytes = op.photoFileToImport?.readBytes()
        repo.saveProfile(op.profile, pendingPhotoBytes = bytes)
      }
      assertEquals(4, repo.profiles.value.size)
    } finally {
      parsed.cleanup()
    }
  }

  // ==================== 4. STANDALONE VALIDATION ====================

  @Test
  fun standaloneValidator_catchesInvalidJsonMissingManifestUnsupportedSchemaCorruptPhotoTraversal_andDoesNotMutateDb() = runTest {
    val repo = newRepo()
    repo.saveProfile(PersonProfile(id = "keep", name = "Existing Contact", phone = "9876543210"))
    val tempDir = tempFolder.newFolder()

    // Invalid JSON
    val badJson = RosterStandaloneValidator.validateStream(
      input = ByteArrayInputStream("{not valid".toByteArray()),
      sourceFileName = "bad.json",
      tempParentDir = tempDir,
      existingProfiles = repo.profiles.value,
    )
    assertFalse(badJson.canContinueToImport)
    assertTrue(badJson.errors.isNotEmpty())

    // Unsupported schema version
    val badVersion = RosterStandaloneValidator.validateStream(
      input = ByteArrayInputStream("""{"version":99,"contacts":[]}""".toByteArray()),
      sourceFileName = "v99.json",
      tempParentDir = tempDir,
      existingProfiles = repo.profiles.value,
    )
    assertFalse(badVersion.canContinueToImport)
    assertTrue(badVersion.errors.isNotEmpty())

    // ZIP missing roster.json
    val missingManifestBytes = ByteArrayOutputStream().apply {
      ZipOutputStream(this).use { z ->
        z.putNextEntry(ZipEntry("readme.txt"))
        z.write("hello".toByteArray())
        z.closeEntry()
      }
    }.toByteArray()
    val missingManifest = RosterStandaloneValidator.validateStream(
      input = ByteArrayInputStream(missingManifestBytes),
      sourceFileName = "no_manifest.zip",
      tempParentDir = tempDir,
      existingProfiles = repo.profiles.value,
    )
    assertFalse(missingManifest.canContinueToImport)
    assertTrue(missingManifest.errors.isNotEmpty())

    // Unsafe archive path traversal
    val traversalBytes = ByteArrayOutputStream().apply {
      ZipOutputStream(this).use { z ->
        z.putNextEntry(ZipEntry("../evil.json"))
        z.write("{}".toByteArray())
        z.closeEntry()
      }
    }.toByteArray()
    val traversal = RosterStandaloneValidator.validateStream(
      input = ByteArrayInputStream(traversalBytes),
      sourceFileName = "evil.zip",
      tempParentDir = tempDir,
      existingProfiles = repo.profiles.value,
    )
    assertFalse(traversal.canContinueToImport)
    assertTrue(traversal.errors.isNotEmpty())

    // Corrupted photo + duplicate phone inside file
    val corruptZipBytes = ByteArrayOutputStream().apply {
      ZipOutputStream(this).use { z ->
        z.putNextEntry(ZipEntry("roster.json"))
        z.write(
          """
          {
            "version": 1,
            "contacts": [
              {"name": "Alpha", "phones": ["9000000010"], "photo_path": "photos/bad.jpg"},
              {"name": "Beta", "phones": ["9000000010"], "photo_path": null}
            ]
          }
          """.trimIndent().toByteArray(),
        )
        z.closeEntry()
        z.putNextEntry(ZipEntry("photos/bad.jpg"))
        z.write("not a real jpeg".toByteArray())
        z.closeEntry()
      }
    }.toByteArray()
    val corruptReport = RosterStandaloneValidator.validateStream(
      input = ByteArrayInputStream(corruptZipBytes),
      sourceFileName = "corrupt_photo.zip",
      tempParentDir = tempDir,
      existingProfiles = repo.profiles.value,
      imageValidator = { file -> RosterArchiveParser.hasValidImageHeader(file) },
    )
    assertEquals(2, corruptReport.validContacts)
    assertEquals(1, corruptReport.corruptPhotos)
    assertEquals(1, corruptReport.duplicatePhonesCount)
    assertTrue(corruptReport.warnings.isNotEmpty())

    // Validation produced ZERO database changes and left no stray staging directories
    assertEquals(1, repo.profiles.value.size)
    assertEquals(0, tempDir.listFiles()?.size ?: 0)
  }
}
