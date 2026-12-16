package com.nexus.prm.data.roster

import com.nexus.prm.data.IntroductionRecord
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.LocalDirectoryRepository
import com.nexus.prm.data.LocalStorageCrypto
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.PostingEntry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RosterImportTest {
  @get:Rule
  val tempFolder = TemporaryFolder()

  // Minimal valid 1x1 PNG bytes
  private val validPngBytes: ByteArray = Base64.getDecoder().decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aN8sAAAAASUVORK5CYII=",
  )

  private val validJpegHeaderBytes: ByteArray = byteArrayOf(
    0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46,
  )

  private val headerOnlyValidator: (File) -> Boolean = { file ->
    RosterArchiveParser.hasValidImageHeader(file)
  }

  private fun newRepo(dir: File = tempFolder.newFolder()): LocalDirectoryRepository =
    LocalDirectoryRepository(
      filesDir = dir,
      crypto = object : LocalStorageCrypto {
        override fun encrypt(plaintext: ByteArray) = plaintext
        override fun decrypt(ciphertext: ByteArray) = ciphertext
      },
    )

  private fun buildZip(entries: List<Pair<String, ByteArray>>): ByteArray =
    ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zip ->
        for ((name, data) in entries) {
          zip.putNextEntry(ZipEntry(name))
          zip.write(data)
          zip.closeEntry()
        }
      }
      baos.toByteArray()
    }

  // ==================== PARSING TESTS ====================

  @Test
  fun parse_validZipWithJsonAndPhotos_resolvesExactPhotoPathsAndMissingPhotos() {
    val json = """
      {
        "version": 1,
        "contacts": [
          {
            "name": "Aarav Sharma",
            "phones": ["9000000001"],
            "service": "IAS",
            "service_batch": "2026",
            "fc_batch": "101st Foundation Course",
            "photo_path": "photos/0001.png",
            "source_page": 1,
            "source_row": 1,
            "unknown_extra_field": "ignored"
          },
          {
            "name": "Diya Nair",
            "phones": ["9000000002"],
            "service": "IPS",
            "service_batch": "2026",
            "photo_path": null
          },
          {
            "name": "Kabir Verma",
            "phones": ["9000000003"],
            "service": "IFS",
            "photo_path": "photos/0003.jpeg"
          }
        ]
      }
    """.trimIndent()

    val zipBytes = buildZip(
      listOf(
        "roster.json" to json.encodeToByteArray(),
        "photos/0001.png" to validPngBytes,
        "photos/0003.jpeg" to validJpegHeaderBytes,
        "missing_photos.txt" to "Diya Nair".encodeToByteArray(),
      ),
    )

    val session = RosterArchiveParser.parseStream(
      input = ByteArrayInputStream(zipBytes),
      sourceFileName = "sample.zip",
      tempParentDir = tempFolder.newFolder(),
      imageValidator = headerOnlyValidator,
    )
    try {
      assertEquals(3, session.contacts.size)
      assertEquals(2, session.photosAvailableCount)
      assertEquals(1, session.photosUnavailableCount)
      assertEquals(RosterPhotoStatus.AVAILABLE, session.contacts[0].photoStatus)
      assertTrue(session.contacts[0].photoFile!!.name == "0001.png")
      assertEquals(RosterPhotoStatus.NOT_PROVIDED, session.contacts[1].photoStatus)
      assertNull(session.contacts[1].photoFile)
      assertEquals(RosterPhotoStatus.AVAILABLE, session.contacts[2].photoStatus)
      assertTrue(session.contacts[2].photoFile!!.name == "0003.jpeg")
    } finally {
      session.cleanup()
    }
    assertFalse(session.tempDir!!.exists())
  }

  @Test
  fun parse_standaloneJsonWithMinimalFields_succeeds() {
    val json = """
      {
        "version": 1,
        "contacts": [
          { "name": "Minimal Officer", "phones": ["9000000010"] }
        ]
      }
    """.trimIndent()

    val session = RosterArchiveParser.parseStream(
      input = ByteArrayInputStream(json.encodeToByteArray()),
      sourceFileName = "roster.json",
      tempParentDir = tempFolder.newFolder(),
      imageValidator = headerOnlyValidator,
    )
    assertNull(session.tempDir)
    assertEquals(1, session.contacts.size)
    assertEquals("Minimal Officer", session.contacts.single().name)
    assertEquals(RosterPhotoStatus.NOT_PROVIDED, session.contacts.single().photoStatus)
  }

  @Test
  fun parse_missingRosterJson_unsupportedVersion_malformedJson_throwValidationErrors() {
    // Missing roster.json
    val noRosterZip = buildZip(listOf("photos/0001.png" to validPngBytes))
    assertThrowsValidation {
      RosterArchiveParser.parseStream(ByteArrayInputStream(noRosterZip), "bad.zip", tempFolder.newFolder(), imageValidator = headerOnlyValidator)
    }

    // Unsupported version
    val badVersion = """{"version": 99, "contacts": []}"""
    assertThrowsValidation {
      RosterArchiveParser.parseStream(ByteArrayInputStream(badVersion.encodeToByteArray()), "roster.json", tempFolder.newFolder(), imageValidator = headerOnlyValidator)
    }

    // Malformed JSON
    val malformed = """{"version": 1, "contacts": ["""
    assertThrowsValidation {
      RosterArchiveParser.parseStream(ByteArrayInputStream(malformed.encodeToByteArray()), "roster.json", tempFolder.newFolder(), imageValidator = headerOnlyValidator)
    }
  }

  @Test
  fun parse_missingAndCorruptedPhotos_reportIssuesWithoutBlockingContact() {
    val json = """
      {
        "version": 1,
        "contacts": [
          { "name": "Missing Photo", "phones": ["9000000011"], "photo_path": "photos/absent.jpeg" },
          { "name": "Corrupt Photo", "phones": ["9000000012"], "photo_path": "photos/corrupt.jpeg" }
        ]
      }
    """.trimIndent()
    val zipBytes = buildZip(
      listOf(
        "roster.json" to json.encodeToByteArray(),
        "photos/corrupt.jpeg" to "not-an-image".encodeToByteArray(),
      ),
    )

    val session = RosterArchiveParser.parseStream(
      input = ByteArrayInputStream(zipBytes),
      sourceFileName = "issues.zip",
      tempParentDir = tempFolder.newFolder(),
      imageValidator = headerOnlyValidator,
    )
    try {
      assertEquals(RosterPhotoStatus.MISSING, session.contacts[0].photoStatus)
      assertNull(session.contacts[0].invalidReason)
      assertEquals(RosterPhotoStatus.CORRUPT, session.contacts[1].photoStatus)
      assertNull(session.contacts[1].invalidReason)
      assertEquals(2, session.photoIssues.size)
    } finally {
      session.cleanup()
    }
  }

  @Test
  fun parse_rejectsUnsafePaths_oversizedArchive_andDuplicateArchiveEntries() {
    // Path traversal
    val traversalZip = buildZip(listOf("../evil.json" to "{}".encodeToByteArray()))
    assertThrowsValidation {
      RosterArchiveParser.parseStream(ByteArrayInputStream(traversalZip), "evil.zip", tempFolder.newFolder(), imageValidator = headerOnlyValidator)
    }

    // Absolute path
    val absoluteZip = buildZip(listOf("/etc/passwd" to "x".encodeToByteArray()))
    assertThrowsValidation {
      RosterArchiveParser.parseStream(ByteArrayInputStream(absoluteZip), "abs.zip", tempFolder.newFolder(), imageValidator = headerOnlyValidator)
    }

    // Oversized archive
    val smallJson = """{"version": 1, "contacts": [{"name":"Big","phones":["9000000001"]}]}""".encodeToByteArray()
    assertThrowsValidation {
      RosterArchiveParser.parseStream(
        input = ByteArrayInputStream(smallJson),
        sourceFileName = "roster.json",
        tempParentDir = tempFolder.newFolder(),
        maxArchiveBytes = 10L,
        imageValidator = headerOnlyValidator,
      )
    }

    // Duplicate archive entries (case-insensitive)
    val dupZip = buildZip(
      listOf(
        "roster.json" to """{"version":1,"contacts":[]}""".encodeToByteArray(),
        "ROSTER.JSON" to """{"version":1,"contacts":[]}""".encodeToByteArray(),
      ),
    )
    assertThrowsValidation {
      RosterArchiveParser.parseStream(ByteArrayInputStream(dupZip), "dup.zip", tempFolder.newFolder(), imageValidator = headerOnlyValidator)
    }
  }

  // ==================== DUPLICATE DETECTION TESTS ====================

  @Test
  fun duplicateDetection_indianVariants_secondaryPhone_email_international_inFile_andAmbiguous() {
    val existing = listOf(
      PersonProfile(
        id = "p1",
        name = "Rahul Kumar",
        phone = "9876543210",
        phones = listOf(
          LabeledContactValue("9876543210", "Personal", isPrimary = true),
          LabeledContactValue("9123456789", "Office", isPrimary = false),
        ),
        email = "rahul@gov.in",
        service = "IAS",
      ),
      PersonProfile(
        id = "p2",
        name = "Tashi Dorji",
        phone = "+975 17123456",
        service = "RCSC",
      ),
      PersonProfile(
        id = "p3",
        name = "Meera Iyer",
        phone = "9888811111",
        email = "meera@gov.in",
        service = "IPS",
      ),
    )

    val incoming = listOf(
      // 0: Matches p1 via +91 with spaces
      parsedContact(0, "Rahul Kumar", phones = listOf("+91 98765-43210"), service = "IAS", serviceBatch = "2026"),
      // 1: Matches p1 via secondary number
      parsedContact(1, "Rahul Kumar", phones = listOf("091234 56789"), service = "IAS"),
      // 2: Matches p3 via email only
      parsedContact(2, "Meera Iyer", phones = emptyList(), emails = listOf("MEERA@gov.in"), service = "IPS", serviceBatch = "2026"),
      // 3: Bhutanese international number preserved (no +91 prefix) and new
      parsedContact(3, "Sonam Wangchuk", phones = listOf("+975 17999888"), service = "RCSC"),
      // 4: Same name & service as p1 but different phone -> CONFLICT (possible match, never auto-merged)
      parsedContact(4, "Rahul Kumar", phones = listOf("9777700000"), service = "IAS"),
      // 5: Duplicate within the incoming roster (same phone as row 3)
      parsedContact(5, "Sonam Duplicate", phones = listOf("+97517999888"), service = "RCSC"),
    )

    val preview = RosterImportEngine.buildPreview(incoming, existing)
    assertEquals(RosterContactClassification.SAFE_UPDATE, preview[0].classification)
    assertEquals("p1", preview[0].matchedProfile?.id)

    assertEquals(RosterContactClassification.UP_TO_DATE, preview[1].classification)
    assertEquals("p1", preview[1].matchedProfile?.id)

    assertEquals(RosterContactClassification.SAFE_UPDATE, preview[2].classification)
    assertEquals("p3", preview[2].matchedProfile?.id)

    assertEquals(RosterContactClassification.NEW, preview[3].classification)
    assertEquals(setOf("97517999888"), RosterImportEngine.canonicalPhoneVariants("+975 17999888"))

    assertEquals(RosterContactClassification.CONFLICT, preview[4].classification)
    assertFalse(preview[4].selected)

    assertEquals(RosterContactClassification.CONFLICT, preview[5].classification)
    assertEquals(3, preview[5].duplicateWithinRosterOfIndex)

    // Separate batch: phone matches p1 and email matches p3 -> AMBIGUOUS
    val mixedBatch = RosterImportEngine.buildPreview(
      incomingContacts = listOf(
        parsedContact(0, "Mixed Identity", phones = listOf("9876543210"), emails = listOf("meera@gov.in")),
      ),
      existingProfiles = existing,
    )
    assertEquals(RosterContactClassification.AMBIGUOUS, mixedBatch.single().classification)
    assertEquals(setOf("p1", "p3"), mixedBatch.single().candidateProfiles.map { it.id }.toSet())
  }

  // ==================== MERGE & IDEMPOTENCY TESTS ====================

  @Test
  fun merge_fillsMissing_appendsContactsAndTags_preservesPersonalData_resolvesConflicts_andIsIdempotent() = runTest {
    val repo = newRepo()
    val existing = repo.saveProfile(
      profile = PersonProfile(
        id = "keep-id-1",
        name = "Rahul Kumar",
        phone = "9876543210",
        phones = listOf(LabeledContactValue("9876543210", "Office", isPrimary = true)),
        email = "rahul.old@example.com",
        whereWeMet = "Met during trekking",
        otherDetails = "Personal note",
        tags = listOf("Trek"),
        postings = listOf(PostingEntry(id = "post-1", organisation = "LBSNAA", designation = "OT", isCurrent = true)),
        introductions = listOf(IntroductionRecord(id = "intro-1", introducerName = "Mentor")),
        isFavourite = true,
        createdAtEpochMs = 500L,
        updatedAtEpochMs = 500L,
      ),
      pendingPhotoBytes = validPngBytes,
    )

    val photoFile = File(tempFolder.newFolder(), "0001.png").apply { writeBytes(validPngBytes) }
    val incoming = parsedContact(
      index = 0,
      name = "Rahul Kumar",
      phones = listOf("+91 98765 43210", "9123456789"),
      emails = listOf("rahul.new@example.com"),
      service = "IAS",
      serviceBatch = "2026",
      fcBatch = "101st Foundation Course",
      tags = listOf("trek", "LBSNAA"),
      photoFile = photoFile,
      photoStatus = RosterPhotoStatus.AVAILABLE,
    )

    val preview = RosterImportEngine.buildPreview(listOf(incoming), repo.profiles.value)
    assertEquals(RosterContactClassification.SAFE_UPDATE, preview.single().classification)
    assertTrue(preview.single().hasPhotoConflict)

    val ops = RosterImportEngine.buildCommitOperations(preview, repo.profiles.value, RosterBulkOptions())
    assertEquals(1, ops.size)
    val result = repo.commitRosterImportBatch(ops, photoCompressor = { it.readBytes() })
    assertEquals(0, result.addedCount)
    assertEquals(1, result.updatedCount)
    assertEquals(1, result.existingPhotosPreservedCount)

    val merged = repo.getProfile("keep-id-1")!!
    assertEquals("keep-id-1", merged.id)
    assertEquals(500L, merged.createdAtEpochMs)
    assertEquals("IAS", merged.service)
    assertEquals("2026", merged.serviceBatch)
    assertEquals("9876543210", merged.primaryPhone())
    assertEquals("Office", merged.resolvedPhones().first().label)
    assertEquals(2, merged.resolvedPhones().size)
    assertEquals(2, merged.resolvedEmails().size)
    assertEquals("Met during trekking", merged.whereWeMet)
    assertTrue(merged.otherDetails.contains("Personal note"))
    assertTrue(merged.otherDetails.contains("Foundation Course batch: 101st Foundation Course"))
    assertEquals(listOf("Trek", "LBSNAA"), merged.tags)
    assertEquals(1, merged.postings.size)
    assertEquals(1, merged.introductions.size)
    assertEquals(existing.photoFileName, merged.photoFileName)
    assertTrue(merged.isFavourite)

    // Repeat import -> UP_TO_DATE and zero commit operations!
    val repeatPreview = RosterImportEngine.buildPreview(listOf(incoming), repo.profiles.value)
    assertEquals(RosterContactClassification.UP_TO_DATE, repeatPreview.single().classification)
    val repeatOps = RosterImportEngine.buildCommitOperations(repeatPreview, repo.profiles.value, RosterBulkOptions())
    assertTrue(repeatOps.isEmpty())

    // Conflict resolution: changing IPS -> IAS when user chooses USE_IMPORTED
    val conflictingIncoming = parsedContact(0, "Rahul Kumar", phones = listOf("9876543210"), service = "IFS")
    val conflictPreview = RosterImportEngine.buildPreview(listOf(conflictingIncoming), repo.profiles.value)
    assertEquals(RosterContactClassification.CONFLICT, conflictPreview.single().classification)
    val resolved = conflictPreview.single().copy(
      selected = true,
      action = RosterItemAction.MERGE,
      fieldChoices = mapOf(RosterConflictField.SERVICE to FieldChoice.USE_IMPORTED),
    )
    val conflictOps = RosterImportEngine.buildCommitOperations(listOf(resolved), repo.profiles.value, RosterBulkOptions())
    repo.commitRosterImportBatch(conflictOps)
    assertEquals("IFS", repo.getProfile("keep-id-1")!!.service)
  }

  // ==================== DATA PROTECTION & BACKUP/RESTORE TESTS ====================

  @Test
  fun dataProtection_safetyBackupFailure_dbRollback_photoFailure_andBackupRestoreSurvival() = runTest {
    val dir = tempFolder.newFolder()
    val repo = newRepo(dir)
    val original = repo.saveProfile(
      PersonProfile(id = "orig-1", name = "Existing Officer", phone = "9000000099"),
      pendingPhotoBytes = validPngBytes,
    )

    // 1. Failed safety backup prevents import
    repo.safetyBackupHook = { throw IOException("Disk full") }
    try {
      repo.createPreImportSafetyBackup()
      fail("Expected safety backup to throw")
    } catch (_: IOException) {
      assertEquals(1, repo.profiles.value.size)
    } finally {
      repo.safetyBackupHook = null
    }

    // 2. Valid safety backup succeeds in separate safety_backups/ folder
    val safetyFile = repo.createPreImportSafetyBackup()
    assertTrue(safetyFile.exists())
    assertTrue(safetyFile.parentFile!!.name == "safety_backups")

    // 3. Database persist failure rolls back changes and deletes staged photos
    val photoFile = File(tempFolder.newFolder(), "new.png").apply { writeBytes(validPngBytes) }
    val newIncoming = parsedContact(0, "New Officer", phones = listOf("9000000088"), photoFile = photoFile, photoStatus = RosterPhotoStatus.AVAILABLE)
    val preview = RosterImportEngine.buildPreview(listOf(newIncoming), repo.profiles.value)
    val ops = RosterImportEngine.buildCommitOperations(preview, repo.profiles.value, RosterBulkOptions())

    repo.beforeSnapshotPersistHook = { throw IOException("Simulated write failure") }
    try {
      repo.commitRosterImportBatch(ops, photoCompressor = { it.readBytes() })
      fail("Expected commit failure")
    } catch (_: IOException) {
      assertEquals(1, repo.profiles.value.size)
      assertNotNull(repo.loadPhotoBytes(original.photoFileName!!))
      val photosDir = File(dir, "photos")
      assertEquals(1, photosDir.listFiles()?.size ?: 0)
    } finally {
      repo.beforeSnapshotPersistHook = null
    }

    // 4. Successful import with photo survives full exportBackup -> inspectBackup -> applyBackup
    val commitRes = repo.commitRosterImportBatch(
      operations = ops,
      createGroupName = "Foundation Course 2026",
      safetyBackupPath = safetyFile.absolutePath,
      photoCompressor = { it.readBytes() },
    )
    assertEquals(1, commitRes.addedCount)
    assertEquals(1, commitRes.photosImportedCount)
    val importedProfile = repo.getProfile(commitRes.importedProfileIds.single())!!
    assertNotNull(importedProfile.photoFileName)
    assertEquals(1, repo.groups.value.size)

    val backupBytes = repo.exportBackup("TestPass123!")
    val restoredRepo = newRepo()
    val inspected = restoredRepo.inspectBackup(backupBytes, "TestPass123!")
    restoredRepo.applyBackup(inspected)
    val restoredImported = restoredRepo.getProfile(importedProfile.id)!!
    assertArrayEquals(validPngBytes, restoredRepo.loadPhotoBytes(restoredImported.photoFileName!!))
  }

  // ==================== UPSC RANK & OTHER DETAILS HARDENING TESTS ====================

  @Test
  fun rankImport_newAndExistingContacts_preservesNotesAndFcBatch_andClassifiesRankOnlyAsSafeUpdate() = runTest {
    val repo = newRepo()
    val existing = repo.saveProfile(
      profile = PersonProfile(
        id = "p-notes",
        name = "Priya Nair",
        phone = "9876500001",
        service = "IAS",
        serviceBatch = "2026",
        otherDetails = "Met during trekking.\nInterested in public policy.",
      ),
      pendingPhotoBytes = validPngBytes,
    )

    // New contact with rank + existing contact with FC batch & rank
    val incoming = listOf(
      parsedContact(
        index = 0,
        name = "New Ranker",
        phones = listOf("9876500002"),
        service = "IAS",
        serviceBatch = "2026",
        otherDetails = "UPSC 2025 Rank 143",
      ),
      parsedContact(
        index = 1,
        name = "Priya Nair",
        phones = listOf("+91 98765 00001"),
        service = "IAS",
        serviceBatch = "2026",
        fcBatch = "101st Foundation Course",
        otherDetails = "UPSC 2025 Rank 143",
      ),
      parsedContact(
        index = 2,
        name = "No Rank Officer",
        phones = listOf("9876500003"),
        service = "IPS",
        serviceBatch = "2026",
        otherDetails = "",
      ),
    )

    val preview = RosterImportEngine.buildPreview(incoming, repo.profiles.value)
    assertEquals(RosterContactClassification.NEW, preview[0].classification)
    assertEquals("UPSC 2025 Rank 143", preview[0].rankPreviewLine)
    assertEquals(RosterRankStatus.ADDED, preview[0].rankStatus)

    assertEquals(RosterContactClassification.SAFE_UPDATE, preview[1].classification)
    assertEquals("UPSC 2025 Rank 143", preview[1].rankPreviewLine)
    assertEquals(RosterRankStatus.ADDED, preview[1].rankStatus)

    assertEquals(RosterContactClassification.NEW, preview[2].classification)
    assertNull(preview[2].rankPreviewLine)

    val ops = RosterImportEngine.buildCommitOperations(preview, repo.profiles.value, RosterBulkOptions())
    repo.commitRosterImportBatch(ops)

    val updatedPriya = repo.getProfile(existing.id)!!
    assertEquals(
      "Met during trekking.\nInterested in public policy.\nFoundation Course batch: 101st Foundation Course\nUPSC 2025 Rank 143",
      updatedPriya.otherDetails,
    )
    assertEquals(existing.photoFileName, updatedPriya.photoFileName)

    // Repeat import (with extra whitespace, CRLF, and case differences) -> UP_TO_DATE and zero changes
    val repeatIncoming = listOf(
      parsedContact(
        index = 0,
        name = "Priya Nair",
        phones = listOf("9876500001"),
        service = "IAS",
        serviceBatch = "2026",
        fcBatch = "101st Foundation Course",
        otherDetails = "  upsc   2025  rank  143 \r\n",
      ),
    )
    val repeatPreview = RosterImportEngine.buildPreview(repeatIncoming, repo.profiles.value)
    assertEquals(RosterContactClassification.UP_TO_DATE, repeatPreview.single().classification)
    assertEquals(RosterRankStatus.SKIPPED, repeatPreview.single().rankStatus)
    assertTrue(RosterImportEngine.buildCommitOperations(repeatPreview, repo.profiles.value, RosterBulkOptions()).isEmpty())

    // Rank-only update on an existing contact that already has FC batch
    val rankOnlyTarget = repo.saveProfile(
      PersonProfile(
        id = "p-rank-only",
        name = "Arjun Rao",
        phone = "9876500004",
        service = "IAS",
        serviceBatch = "2026",
        otherDetails = "Foundation Course batch: 101st Foundation Course",
      ),
    )
    val rankOnlyPreview = RosterImportEngine.buildPreview(
      listOf(
        parsedContact(
          index = 0,
          name = "Arjun Rao",
          phones = listOf("9876500004"),
          service = "IAS",
          serviceBatch = "2026",
          fcBatch = "101st Foundation Course",
          otherDetails = "UPSC 2025 Rank 57",
        ),
      ),
      repo.profiles.value,
    )
    assertEquals(RosterContactClassification.SAFE_UPDATE, rankOnlyPreview.single().classification)
    assertEquals(RosterRankStatus.ADDED, rankOnlyPreview.single().rankStatus)
    repo.commitRosterImportBatch(
      RosterImportEngine.buildCommitOperations(rankOnlyPreview, repo.profiles.value, RosterBulkOptions()),
    )
    assertEquals(
      "Foundation Course batch: 101st Foundation Course\nUPSC 2025 Rank 57",
      repo.getProfile(rankOnlyTarget.id)!!.otherDetails,
    )
  }

  @Test
  fun rankComparison_distinguishesPartialNumbers_differentYears_andResolvesSameYearConflictInPlace() = runTest {
    val repo = newRepo()
    val profile = repo.saveProfile(
      PersonProfile(
        id = "p-ranks",
        name = "Siddharth Sen",
        phone = "9876500010",
        service = "IAS",
        serviceBatch = "2026",
        otherDetails = "Room 143 in hostel\nUPSC 2025 Rank 143",
      ),
      pendingPhotoBytes = validPngBytes,
    )

    // Arbitrary personal note with number is NOT parsed as a rank
    assertNull(RosterImportEngine.parseUpscRankLine("Room 143 in hostel"))
    assertNull(RosterImportEngine.parseUpscRankLine("Met UPSC 2025 Rank 143 batchmate"))
    assertEquals(UpscRankLine(2025, 143, "UPSC 2025 Rank 143"), RosterImportEngine.parseUpscRankLine("  UPSC 2025 Rank 143 "))

    // Rank 1 vs Rank 143 (same year) -> CONFLICT (NOT treated as substring match!)
    val rank1Preview = RosterImportEngine.buildPreview(
      listOf(parsedContact(0, "Siddharth Sen", phones = listOf("9876500010"), service = "IAS", serviceBatch = "2026", otherDetails = "UPSC 2025 Rank 1")),
      repo.profiles.value,
    )
    assertEquals(RosterContactClassification.CONFLICT, rank1Preview.single().classification)
    assertEquals(RosterConflictField.UPSC_RANK, rank1Preview.single().differences.single().field)
    assertEquals(RosterRankStatus.CONFLICT, rank1Preview.single().rankStatus)

    // Rank 14 vs Rank 143 (same year) -> CONFLICT (NOT treated as substring match!)
    val rank14Preview = RosterImportEngine.buildPreview(
      listOf(parsedContact(0, "Siddharth Sen", phones = listOf("9876500010"), service = "IAS", serviceBatch = "2026", otherDetails = "UPSC 2025 Rank 14")),
      repo.profiles.value,
    )
    assertEquals(RosterContactClassification.CONFLICT, rank14Preview.single().classification)
    assertEquals(RosterConflictField.UPSC_RANK, rank14Preview.single().differences.single().field)

    // Different year (2024 vs 2025) -> SAFE_UPDATE, preserves BOTH years!
    val diffYearPreview = RosterImportEngine.buildPreview(
      listOf(parsedContact(0, "Siddharth Sen", phones = listOf("9876500010"), service = "IAS", serviceBatch = "2026", otherDetails = "UPSC 2024 Rank 57")),
      repo.profiles.value,
    )
    assertEquals(RosterContactClassification.SAFE_UPDATE, diffYearPreview.single().classification)
    repo.commitRosterImportBatch(
      RosterImportEngine.buildCommitOperations(diffYearPreview, repo.profiles.value, RosterBulkOptions()),
    )
    assertEquals(
      "Room 143 in hostel\nUPSC 2025 Rank 143\nUPSC 2024 Rank 57",
      repo.getProfile(profile.id)!!.otherDetails,
    )

    // Resolve same-year conflict (2025: 143 -> 14) with USE_IMPORTED -> replaces ONLY the 2025 line!
    val conflictPreview = RosterImportEngine.buildPreview(
      listOf(parsedContact(0, "Siddharth Sen", phones = listOf("9876500010"), service = "IAS", serviceBatch = "2026", otherDetails = "UPSC 2025 Rank 14")),
      repo.profiles.value,
    )
    assertEquals(RosterContactClassification.CONFLICT, conflictPreview.single().classification)
    val resolvedReplace = conflictPreview.single().copy(
      selected = true,
      action = RosterItemAction.MERGE,
      fieldChoices = mapOf(RosterConflictField.UPSC_RANK to FieldChoice.USE_IMPORTED),
    )
    repo.commitRosterImportBatch(
      RosterImportEngine.buildCommitOperations(listOf(resolvedReplace), repo.profiles.value, RosterBulkOptions()),
    )
    val afterReplace = repo.getProfile(profile.id)!!
    assertEquals(
      "Room 143 in hostel\nUPSC 2025 Rank 14\nUPSC 2024 Rank 57",
      afterReplace.otherDetails,
    )
    assertEquals(profile.photoFileName, afterReplace.photoFileName)

    // Missing incoming rank preserves existing ranks
    val noIncomingRank = RosterImportEngine.buildPreview(
      listOf(parsedContact(0, "Siddharth Sen", phones = listOf("9876500010"), service = "IAS", serviceBatch = "2026", otherDetails = "")),
      repo.profiles.value,
    )
    assertEquals(RosterContactClassification.UP_TO_DATE, noIncomingRank.single().classification)
    assertEquals(RosterRankStatus.PRESERVED, noIncomingRank.single().rankStatus)
  }

  private fun parsedContact(
    index: Int,
    name: String,
    phones: List<String> = emptyList(),
    emails: List<String> = emptyList(),
    service: String = "",
    serviceBatch: String = "",
    fcBatch: String = "",
    tags: List<String> = emptyList(),
    photoFile: File? = null,
    photoStatus: RosterPhotoStatus = RosterPhotoStatus.NOT_PROVIDED,
    otherDetails: String = "",
  ) = ParsedRosterContact(
    index = index,
    rowKey = "roster-$index",
    name = name,
    phones = phones,
    emails = emails,
    service = service,
    serviceBatch = serviceBatch,
    fcBatch = fcBatch,
    trainingGroup = "",
    cadre = "",
    designation = "",
    organisation = "",
    category = "",
    tags = tags,
    photoPath = photoFile?.name,
    photoFile = photoFile,
    photoStatus = photoStatus,
    otherDetails = otherDetails,
    sourcePage = null,
    sourceRow = null,
  )

  private fun assertThrowsValidation(block: () -> Unit) {
    try {
      block()
      fail("Expected RosterValidationException")
    } catch (_: RosterValidationException) {
      // expected
    }
  }
}
