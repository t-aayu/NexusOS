package com.nexus.prm.data.export

import com.nexus.prm.data.AndroidContactImportRules
import com.nexus.prm.data.AutoImportIgnoreState
import com.nexus.prm.data.DeviceContact
import com.nexus.prm.data.IntroductionRecord
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.LocalDirectoryRepository
import com.nexus.prm.data.LocalStorageCrypto
import com.nexus.prm.data.PersonProfile
import java.util.concurrent.atomic.AtomicBoolean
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

class AndroidContactsExportTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private val googleAccount = ExportAccountDestination(
    accountName = "officer@example.com",
    accountType = "com.google",
    displayLabel = "Google (officer@example.com)",
    isSyncable = true,
  )

  private val deviceAccount = ExportAccountDestination(
    accountName = null,
    accountType = null,
    displayLabel = "Device (Local)",
    isSyncable = false,
    isLocal = true,
  )

  private fun newRepo(): LocalDirectoryRepository =
    LocalDirectoryRepository(
      filesDir = tempFolder.newFolder(),
      crypto = object : LocalStorageCrypto {
        override fun encrypt(plaintext: ByteArray) = plaintext
        override fun decrypt(ciphertext: ByteArray) = ciphertext
      },
    )

  private class InMemoryExportHistoryStore(
    deviceId: String = "device-A",
  ) : AndroidExportHistoryStore {
    private val _state = MutableStateFlow(ExportHistoryState(deviceInstallationId = deviceId))
    override val state: StateFlow<ExportHistoryState> = _state.asStateFlow()

    override fun recordOperation(operation: ExportHistoryOperation) {
      val cur = _state.value
      _state.value = cur.copy(
        operations = (listOf(operation) + cur.operations.filterNot { it.operationId == operation.operationId }).take(50),
      )
    }

    override fun markOperationUndone(operationId: String, undoneAtEpochMs: Long) {
      val cur = _state.value
      _state.value = cur.copy(
        operations = cur.operations.map { if (it.operationId == operationId) it.copy(undoneAtEpochMs = undoneAtEpochMs) else it },
      )
    }

    override fun clearHistory() {
      _state.value = _state.value.copy(operations = emptyList())
    }

    override fun savePreferences(preferences: ExportPreferencesSnapshot) {
      _state.value = _state.value.copy(preferences = preferences)
    }

    override fun latestLinkByProfileId(): Map<String, ExportedContactRecord> {
      val map = linkedMapOf<String, ExportedContactRecord>()
      for (op in _state.value.operations) {
        if (op.undoneAtEpochMs != null) continue
        for (rec in op.records) {
          if ((rec.outcome == ExportRecordOutcome.CREATED || rec.outcome == ExportRecordOutcome.UPDATED) &&
            rec.rawContactId != null &&
            rec.profileId !in map
          ) {
            map[rec.profileId] = rec
          }
        }
      }
      return map
    }

    override fun invalidateForDeviceMigration(newDeviceInstallationId: String) {
      if (_state.value.deviceInstallationId != newDeviceInstallationId) {
        _state.value = ExportHistoryState(deviceInstallationId = newDeviceInstallationId)
      }
    }
  }

  private class FakeAndroidContactsGateway(
    var readGranted: Boolean = true,
    var writeGranted: Boolean = true,
    var accounts: List<ExportAccountDestination> = listOf(
      ExportAccountDestination("officer@example.com", "com.google", "Google (officer@example.com)", isSyncable = true),
    ),
    var failCreateForDisplayName: String? = null,
    var failPhotoWrite: Boolean = false,
    var revokeWriteAfterCreates: Int? = null,
  ) : AndroidContactsGateway {
    private var nextRawId = 100L
    private var nextGroupId = 500L
    private var createCounter = 0

    val contacts = linkedMapOf<Long, ExistingAndroidRawContact>()
    val groups = mutableListOf<AndroidGroupInfo>()

    fun seed(raw: ExistingAndroidRawContact) {
      contacts[raw.rawContactId] = raw
      if (raw.rawContactId >= nextRawId) nextRawId = raw.rawContactId + 1
    }

    override fun hasReadPermission(): Boolean = readGranted
    override fun hasWritePermission(): Boolean = writeGranted
    override fun discoverWritableAccounts(): List<ExportAccountDestination> = if (readGranted) accounts else emptyList()
    override fun readAllRawContacts(): List<ExistingAndroidRawContact> = if (readGranted) contacts.values.toList() else emptyList()
    override fun readRawContactById(rawContactId: Long): ExistingAndroidRawContact? = contacts[rawContactId]

    override fun readGroupsForAccount(destination: ExportAccountDestination): List<AndroidGroupInfo> =
      groups.filter { it.accountName == destination.accountName && it.accountType == destination.accountType }

    override fun findOrCreateGroup(destination: ExportAccountDestination, title: String): AndroidGroupInfo? {
      val existing = readGroupsForAccount(destination).firstOrNull { it.title.equals(title, ignoreCase = true) }
      if (existing != null) return existing
      val created = AndroidGroupInfo(nextGroupId++, title, destination.accountName, destination.accountType)
      groups += created
      return created
    }

    override fun createContact(request: ContactWriteRequest): ContactWriteResult {
      if (failCreateForDisplayName != null && request.displayName.contains(failCreateForDisplayName!!)) {
        throw IllegalStateException("Simulated ContactsProvider failure")
      }
      val id = nextRawId++
      val photoOk = request.photoBytes != null && !failPhotoWrite
      val photoErr = if (request.photoBytes != null && failPhotoWrite) "Simulated photo write error" else null
      val raw = ExistingAndroidRawContact(
        rawContactId = id,
        contactId = id,
        lookupKey = "lk-$id",
        accountName = request.destination.accountName,
        accountType = request.destination.accountType,
        version = 1,
        isReadOnly = false,
        displayName = request.displayName,
        phones = request.phones,
        emails = request.emails,
        organisation = request.organisation.orEmpty(),
        designation = request.designation.orEmpty(),
        notes = request.notes.orEmpty(),
        hasPhoto = photoOk,
        photoBytes = if (photoOk) request.photoBytes else null,
        groupIds = listOfNotNull(request.groupId).toSet(),
        linkedRawContactCount = 1,
      )
      contacts[id] = raw
      createCounter++
      if (revokeWriteAfterCreates != null && createCounter >= revokeWriteAfterCreates!!) {
        writeGranted = false
      }
      return ContactWriteResult(
        rawContactId = id,
        contactId = id,
        lookupKey = raw.lookupKey,
        postWriteVersion = raw.version,
        photoWritten = photoOk,
        photoError = photoErr,
      )
    }

    override fun updateContact(request: ContactUpdateRequest): ContactWriteResult {
      val cur = contacts[request.rawContactId] ?: throw IllegalStateException("Missing rawContact")
      val photoOk = request.photoBytesToWrite != null && !failPhotoWrite
      val photoErr = if (request.photoBytesToWrite != null && failPhotoWrite) "Simulated photo write error" else null
      val updated = cur.copy(
        version = cur.version + 1,
        displayName = request.updateDisplayName ?: cur.displayName,
        phones = cur.phones + request.phonesToAppend,
        emails = cur.emails + request.emailsToAppend,
        organisation = request.updateOrganisation ?: cur.organisation,
        designation = request.updateDesignation ?: cur.designation,
        notes = request.updateNotes ?: cur.notes,
        hasPhoto = cur.hasPhoto || photoOk,
        photoBytes = if (photoOk) request.photoBytesToWrite else cur.photoBytes,
        groupIds = cur.groupIds + listOfNotNull(request.groupIdToAdd),
      )
      contacts[request.rawContactId] = updated
      return ContactWriteResult(
        rawContactId = updated.rawContactId,
        contactId = updated.contactId,
        lookupKey = updated.lookupKey,
        postWriteVersion = updated.version,
        photoWritten = photoOk,
        photoError = photoErr,
      )
    }

    override fun deleteRawContact(rawContactId: Long): Boolean = contacts.remove(rawContactId) != null
  }

  // ==================== 1. NAMING TESTS ====================

  @Test
  fun naming_presets_missingFields_custom_unicode_validation_andNoDuplicateSuffix() {
    val full = PersonProfile(
      id = "1",
      name = "Rahul Kumar",
      service = "IAS",
      serviceBatch = "2026",
      cadre = "Bihar",
      designation = "DM",
      organisation = "GoB",
    )
    assertEquals("Rahul Kumar", ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.ORIGINAL_NAME))
    assertEquals("Rahul Kumar IAS", ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.NAME_SERVICE))
    assertEquals("Rahul Kumar IAS 2026", ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.NAME_SERVICE_BATCH))
    assertEquals("Rahul Kumar IAS Bihar", ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.NAME_SERVICE_CADRE))
    assertEquals("Rahul Kumar IAS 2026 Bihar", ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.NAME_SERVICE_BATCH_CADRE))
    assertEquals("Rahul Kumar (IAS 2026)", ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS))
    assertEquals("Rahul Kumar (IAS 2026 Bihar)", ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.NAME_SERVICE_BATCH_CADRE_BRACKETS))

    // Custom formatting with {batch2}
    assertEquals(
      "Rahul Kumar (IAS-26)",
      ContactNamingFormatter.formatDisplayName(full, ExportNamingPreset.CUSTOM, "{name} ({service}-{batch2})"),
    )

    // Missing fields & empty brackets removed
    val missingBatch = full.copy(serviceBatch = "", cadre = "")
    assertEquals("Rahul Kumar (IAS)", ContactNamingFormatter.formatDisplayName(missingBatch, ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS))
    val onlyName = full.copy(service = "", serviceBatch = "", cadre = "")
    assertEquals("Rahul Kumar", ContactNamingFormatter.formatDisplayName(onlyName, ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS))

    // Unicode / Indian language name preserved
    val hindi = full.copy(name = "राहुल कुमार", service = "IAS", serviceBatch = "2026")
    assertEquals("राहुल कुमार (IAS 2026)", ContactNamingFormatter.formatDisplayName(hindi, ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS))

    // Repeated suffix prevented when name already includes service
    val alreadySuffixed = full.copy(name = "Rahul Kumar (IAS 2026)")
    assertEquals("Rahul Kumar (IAS 2026)", ContactNamingFormatter.formatDisplayName(alreadySuffixed, ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS))

    // Validation: require {name} and reject unsupported placeholders
    assertNotNull(ContactNamingFormatter.validateTemplate("{service} {batch}"))
    assertNotNull(ContactNamingFormatter.validateTemplate("{name} {unknown_token}"))
    assertNull(ContactNamingFormatter.validateTemplate("{name} ({service}-{batch2})"))
  }

  // ==================== 2. DUPLICATE MATCHING TESTS ====================

  @Test
  fun duplicateMatching_indianInternationalBhutaneseSecondaryEmailNameCrossAccountReadOnlyAndBatchOverlap() {
    val existingRaws = listOf(
      ExistingAndroidRawContact(
        rawContactId = 1,
        contactId = 1,
        accountName = googleAccount.accountName,
        accountType = googleAccount.accountType,
        displayName = "Ananya",
        phones = listOf(LabeledContactValue("9876543210", "Mobile")),
      ),
      ExistingAndroidRawContact(
        rawContactId = 2,
        contactId = 2,
        accountName = googleAccount.accountName,
        accountType = googleAccount.accountType,
        displayName = "Tashi Dorji",
        phones = listOf(LabeledContactValue("+975 17 123456", "Mobile")),
      ),
      ExistingAndroidRawContact(
        rawContactId = 3,
        contactId = 3,
        accountName = googleAccount.accountName,
        accountType = googleAccount.accountType,
        displayName = "Secondary Match",
        phones = listOf(
          LabeledContactValue("9000000001", "Work"),
          LabeledContactValue("09123456789", "Home"),
        ),
      ),
      ExistingAndroidRawContact(
        rawContactId = 4,
        contactId = 4,
        accountName = googleAccount.accountName,
        accountType = googleAccount.accountType,
        displayName = "Email Only",
        emails = listOf(LabeledContactValue("meera@gov.in", "Work")),
      ),
      ExistingAndroidRawContact(
        rawContactId = 5,
        contactId = 5,
        accountName = googleAccount.accountName,
        accountType = googleAccount.accountType,
        displayName = "Same Name",
        phones = listOf(LabeledContactValue("9999900001", "Mobile")),
      ),
      ExistingAndroidRawContact(
        rawContactId = 6,
        contactId = 6,
        accountName = null,
        accountType = null,
        displayName = "Other Account",
        phones = listOf(LabeledContactValue("9888877777", "Mobile")),
      ),
      ExistingAndroidRawContact(
        rawContactId = 7,
        contactId = 7,
        accountName = googleAccount.accountName,
        accountType = googleAccount.accountType,
        isReadOnly = true,
        displayName = "Read Only Contact",
        phones = listOf(LabeledContactValue("9777766666", "Mobile")),
      ),
    )

    val profiles = listOf(
      // Equivalent +91 format matches 9876543210; customised Android name -> CONFLICT (for review)
      PersonProfile(id = "p1", name = "Ananya Roy", phone = "+91 98765 43210", service = "IAS", serviceBatch = "2026"),
      // Bhutanese number matches existing Bhutanese number
      PersonProfile(id = "p2", name = "Tashi Dorji", phone = "+97517123456", service = "BCSC"),
      // Secondary number match (09123456789 == 9123456789)
      PersonProfile(id = "p3", name = "Secondary Match", phone = "9123456789", service = "IPS"),
      // Unique email match
      PersonProfile(id = "p4", name = "Email Only", email = "MEERA@GOV.IN", service = "IFS"),
      // Same name but different phone -> NOT auto-merged, flagged AMBIGUOUS for review
      PersonProfile(id = "p5", name = "Same Name", phone = "9999900002"),
      // Cross-account match -> CONFLICT / review
      PersonProfile(id = "p6", name = "Other Account", phone = "9888877777"),
      // Read-only match -> READ_ONLY
      PersonProfile(id = "p7", name = "Read Only Contact", phone = "9777766666"),
      // Different identifiers matching different Android contacts (phone -> raw 1, email -> raw 4) -> AMBIGUOUS
      PersonProfile(id = "p8", name = "Split Match", phone = "9876543210", email = "meera@gov.in"),
      // Two NexusOS profiles sharing a phone number in same selection
      PersonProfile(id = "p9", name = "Shared A", phone = "+44 7700 900123"),
      PersonProfile(id = "p10", name = "Shared B", phone = "+44 7700 900123"),
    )

    val preview = AndroidExportEngine.buildPreview(
      profiles = profiles,
      existingRawContacts = existingRaws,
      destination = googleAccount,
      namingPreset = ExportNamingPreset.ORIGINAL_NAME,
      customTemplate = "{name}",
      fieldSelection = ExportFieldSelection(),
    ).associateBy { it.profile.id }

    assertEquals(1L, preview["p1"]?.matchedRawContact?.rawContactId)
    assertEquals(ExportClassification.CONFLICT, preview["p1"]?.classification)
    assertEquals(2L, preview["p2"]?.matchedRawContact?.rawContactId)
    assertEquals(ExportClassification.SAFE_UPDATE, preview["p2"]?.classification)
    assertEquals(3L, preview["p3"]?.matchedRawContact?.rawContactId)
    assertEquals(4L, preview["p4"]?.matchedRawContact?.rawContactId)
    assertEquals(ExportClassification.AMBIGUOUS, preview["p5"]?.classification)
    assertEquals(ExportClassification.CONFLICT, preview["p6"]?.classification)
    assertEquals(ExportClassification.READ_ONLY, preview["p7"]?.classification)
    assertEquals(ExportClassification.AMBIGUOUS, preview["p8"]?.classification)
    assertEquals(ExportClassification.CONFLICT, preview["p9"]?.classification)
    assertEquals(ExportClassification.CONFLICT, preview["p10"]?.classification)
  }

  // ==================== 3. INFORMATION PROTECTION TESTS ====================

  @Test
  fun informationProtection_excludesSensitiveByDefault_isolatesRankFromOtherDetails_preservesAndroidData() {
    val profile = PersonProfile(
      id = "priv-1",
      name = "Vikram Sen",
      phone = "9811122233",
      phones = listOf(LabeledContactValue("9811122233", "Camp Office", isPrimary = true)),
      service = "IAS",
      serviceBatch = "2026",
      cadre = "UP",
      otherDetails = "Foundation Course: 101st Foundation Course\nUPSC 2025 Rank 42\nMet at Mussoorie alumni dinner",
      whereWeMet = "Very private personal note",
      tags = listOf("CloseFriend"),
      introductions = listOf(IntroductionRecord(id = "i1", introducerName = "Senior Officer")),
    )

    // Default field selection: rank, FC, other details, notes, tags, introduced-by ALL excluded
    val defaultNotes = AndroidNotesFormatter.buildNexusNotesSection(profile, ExportFieldSelection())!!
    assertTrue(defaultNotes.contains("Service: IAS"))
    assertTrue(defaultNotes.contains("Service Batch: 2026"))
    assertTrue(defaultNotes.contains("Cadre: UP"))
    assertFalse(defaultNotes.contains("Rank 42"))
    assertFalse(defaultNotes.contains("101st Foundation Course"))
    assertFalse(defaultNotes.contains("Mussoorie"))
    assertFalse(defaultNotes.contains("Very private"))
    assertFalse(defaultNotes.contains("Senior Officer"))
    assertFalse(defaultNotes.contains("CloseFriend"))

    // Enabling Other Details alone MUST NOT include Rank or Foundation Course
    val otherOnly = AndroidNotesFormatter.buildNexusNotesSection(
      profile,
      ExportFieldSelection(includeOtherDetails = true, includeUpscRank = false, includeFoundationCourse = false),
    )!!
    assertTrue(otherOnly.contains("Mussoorie alumni dinner"))
    assertFalse(otherOnly.contains("Rank 42"))
    assertFalse(otherOnly.contains("101st Foundation Course"))

    // Enabling Foundation Course alone exports only FC line
    val fcOnly = AndroidNotesFormatter.buildNexusNotesSection(
      profile,
      ExportFieldSelection(includeFoundationCourse = true, includeOtherDetails = false, includeUpscRank = false),
    )!!
    assertTrue(fcOnly.contains("101st Foundation Course"))
    assertFalse(fcOnly.contains("Rank 42"))
    assertFalse(fcOnly.contains("Mussoorie"))

    // Existing Android personal notes preserved when appending NexusOS section
    val merged = AndroidNotesFormatter.analyzeNotesMerge(
      existingNotes = "School friend from Delhi",
      incomingNexusSection = defaultNotes,
      lastExportedSection = null,
    )
    assertEquals(AndroidNotesFormatter.NotesMergeStatus.APPEND_NEW_SECTION, merged.status)
    assertTrue(merged.mergedNotes.startsWith("School friend from Delhi"))
    assertTrue(merged.mergedNotes.contains("NexusOS\nService: IAS"))
  }

  // ==================== 4. EXPORT, RECOVERY & IDEMPOTENCY TESTS ====================

  @Test
  fun export_groupAssignment_repeatIdempotency_changeDetection_andManualNotesConflict() = runTest {
    val repo = newRepo()
    val photo = byteArrayOf(10, 20, 30, 40)
    val saved = repo.saveProfile(
      PersonProfile(
        id = "exp-1",
        name = "Aarav Mehta",
        phone = "9876500001",
        phones = listOf(LabeledContactValue("9876500001", "Camp Office", isPrimary = true)),
        service = "IAS",
        serviceBatch = "2026",
        cadre = "Gujarat",
      ),
      pendingPhotoBytes = photo,
    )
    val gateway = FakeAndroidContactsGateway()
    val store = InMemoryExportHistoryStore()
    val exporter = AndroidContactsExporter(repo, gateway, store)
    val selection = ExportFieldSelection()

    // First export with group
    val preview1 = AndroidExportEngine.buildPreview(
      profiles = listOf(saved),
      existingRawContacts = gateway.readAllRawContacts(),
      destination = googleAccount,
      namingPreset = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS,
      customTemplate = "{name} ({service} {batch})",
      fieldSelection = selection,
    )
    assertEquals(ExportClassification.NEW, preview1.single().classification)
    val summary1 = exporter.executeExport(preview1, googleAccount, selection, groupTitle = "LBSNAA 101st FC")
    assertEquals(1, summary1.createdCount)
    assertEquals(1, summary1.photosExportedCount)
    assertEquals(1, gateway.contacts.size)
    val createdRaw = gateway.contacts.values.single()
    assertEquals("Aarav Mehta (IAS 2026)", createdRaw.displayName)
    assertEquals("Camp Office", createdRaw.phones.single().label)
    assertEquals(1, createdRaw.groupIds.size)

    // Repeat export -> ALREADY_SAVED, zero writes
    val groupId = gateway.groups.single().groupId
    val preview2 = AndroidExportEngine.buildPreview(
      profiles = listOf(saved),
      existingRawContacts = gateway.readAllRawContacts(),
      destination = googleAccount,
      namingPreset = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS,
      customTemplate = "{name} ({service} {batch})",
      fieldSelection = selection,
      exportLinksByProfileId = store.latestLinkByProfileId(),
      targetGroupId = groupId,
    )
    assertEquals(ExportClassification.ALREADY_SAVED, preview2.single().classification)

    // Change NexusOS profile (add secondary phone) -> SAFE_UPDATE
    val updatedProfile = repo.saveProfile(
      saved.copy(
        phones = saved.resolvedPhones() + LabeledContactValue("9876500002", "Personal", isPrimary = false),
      ),
    )
    val preview3 = AndroidExportEngine.buildPreview(
      profiles = listOf(updatedProfile),
      existingRawContacts = gateway.readAllRawContacts(),
      destination = googleAccount,
      namingPreset = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS,
      customTemplate = "{name} ({service} {batch})",
      fieldSelection = selection,
      exportLinksByProfileId = store.latestLinkByProfileId(),
      targetGroupId = groupId,
    )
    assertEquals(ExportClassification.SAFE_UPDATE, preview3.single().classification)
    val summary3 = exporter.executeExport(preview3, googleAccount, selection, groupTitle = "LBSNAA 101st FC")
    assertEquals(1, summary3.updatedCount)
    assertEquals(2, gateway.contacts.values.single().phones.size)

    // Independently modify Android NexusOS notes -> detected as CONFLICT
    val rawId = gateway.contacts.keys.single()
    gateway.contacts[rawId] = gateway.contacts[rawId]!!.copy(
      notes = "NexusOS\nService: IAS\nCustom manual edit",
    )
    val preview4 = AndroidExportEngine.buildPreview(
      profiles = listOf(updatedProfile),
      existingRawContacts = gateway.readAllRawContacts(),
      destination = googleAccount,
      namingPreset = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS,
      customTemplate = "{name} ({service} {batch})",
      fieldSelection = selection,
      exportLinksByProfileId = store.latestLinkByProfileId(),
      targetGroupId = groupId,
    )
    assertEquals(ExportClassification.CONFLICT, preview4.single().classification)
    assertTrue(preview4.single().differences.any { it.field == ExportConflictField.NOTES })
  }

  @Test
  fun export_handlesPermissionDeniedRevokedProviderFailurePhotoFailureCancellationAndRetry() = runTest {
    val repo = newRepo()
    val p1 = repo.saveProfile(PersonProfile(id = "r1", name = "Officer One", phone = "9000000011"), pendingPhotoBytes = byteArrayOf(1, 2, 3))
    val p2 = repo.saveProfile(PersonProfile(id = "r2", name = "Officer Two", phone = "9000000012"))

    // 1. Permission denied -> fails safely without writes
    val deniedGateway = FakeAndroidContactsGateway(writeGranted = false)
    val store = InMemoryExportHistoryStore()
    val deniedExporter = AndroidContactsExporter(repo, deniedGateway, store)
    val preview = AndroidExportEngine.buildPreview(
      profiles = listOf(p1, p2),
      existingRawContacts = emptyList(),
      destination = googleAccount,
      namingPreset = ExportNamingPreset.ORIGINAL_NAME,
      customTemplate = "{name}",
      fieldSelection = ExportFieldSelection(),
    )
    val deniedRes = deniedExporter.executeExport(preview, googleAccount, ExportFieldSelection())
    assertEquals(2, deniedRes.failedCount)
    assertEquals(0, deniedGateway.contacts.size)

    // 2. Photo write fails but contact still succeeds; provider fails on Officer Two
    val partialGateway = FakeAndroidContactsGateway(
      failCreateForDisplayName = "Officer Two",
      failPhotoWrite = true,
    )
    val partialExporter = AndroidContactsExporter(repo, partialGateway, store)
    val partialRes = partialExporter.executeExport(preview, googleAccount, ExportFieldSelection())
    assertEquals(1, partialRes.createdCount)
    assertEquals(1, partialRes.photoFailuresCount)
    assertEquals(1, partialRes.failedCount)
    assertEquals(listOf("r2"), partialRes.failedProfileIds)

    // 3. Retry only failed contact after provider recovers
    partialGateway.failCreateForDisplayName = null
    val retryPreview = AndroidExportEngine.buildPreview(
      profiles = listOf(p2),
      existingRawContacts = partialGateway.readAllRawContacts(),
      destination = googleAccount,
      namingPreset = ExportNamingPreset.ORIGINAL_NAME,
      customTemplate = "{name}",
      fieldSelection = ExportFieldSelection(),
      exportLinksByProfileId = store.latestLinkByProfileId(),
    )
    val retryRes = partialExporter.executeExport(retryPreview, googleAccount, ExportFieldSelection())
    assertEquals(1, retryRes.createdCount)
    assertEquals(2, partialGateway.contacts.size)

    // 4. Cancellation stops before writing
    val cancelFlag = AtomicBoolean(true)
    val cancelRes = partialExporter.executeExport(preview, googleAccount, ExportFieldSelection(), cancelFlag = cancelFlag)
    assertTrue(cancelRes.cancelled)
    assertEquals(0, cancelRes.createdCount)

    // 5. Permission revoked mid-batch
    val revokeGateway = FakeAndroidContactsGateway(revokeWriteAfterCreates = 1)
    val revokeExporter = AndroidContactsExporter(repo, revokeGateway, InMemoryExportHistoryStore())
    val revokeRes = revokeExporter.executeExport(preview, googleAccount, ExportFieldSelection())
    assertEquals(1, revokeRes.createdCount)
    assertEquals(1, revokeRes.failedCount)
  }

  // ==================== 5. SAFE UNDO & DEVICE MIGRATION TESTS ====================

  @Test
  fun safeUndo_removesOnlyUnmodifiedCreated_preservesModifiedUpdatedAggregated_respects7DayWindow_andMigrationInvalidates() = runTest {
    val repo = newRepo()
    val gateway = FakeAndroidContactsGateway()
    val store = InMemoryExportHistoryStore("device-1")
    val exporter = AndroidContactsExporter(repo, gateway, store)

    // Seed: 101 unmodified created, 102 modified version, 103 linked/aggregated with another account, 104 pre-existing updated
    gateway.seed(ExistingAndroidRawContact(101, 101, "lk-101", googleAccount.accountName, googleAccount.accountType, version = 1, displayName = "Clean New", linkedRawContactCount = 1))
    gateway.seed(ExistingAndroidRawContact(102, 102, "lk-102", googleAccount.accountName, googleAccount.accountType, version = 2, displayName = "Modified New", linkedRawContactCount = 1))
    gateway.seed(ExistingAndroidRawContact(103, 103, "lk-103", googleAccount.accountName, googleAccount.accountType, version = 1, displayName = "Aggregated New", linkedRawContactCount = 2))
    gateway.seed(ExistingAndroidRawContact(104, 104, "lk-104", googleAccount.accountName, googleAccount.accountType, version = 2, displayName = "PreExisting Updated", linkedRawContactCount = 1))

    val now = 1_700_000_000_000L
    val op = ExportHistoryOperation(
      operationId = "op-1",
      timestampEpochMs = now - 1000L,
      destinationLabel = googleAccount.displayLabel,
      accountName = googleAccount.accountName,
      accountType = googleAccount.accountType,
      createdCount = 4,
      updatedCount = 1,
      records = listOf(
        ExportedContactRecord("p1", 101, 101, "lk-101", googleAccount.accountName, googleAccount.accountType, ExportRecordOutcome.CREATED, "fp1", postExportVersion = 1, exportedDisplayName = "Clean New"),
        ExportedContactRecord("p2", 102, 102, "lk-102", googleAccount.accountName, googleAccount.accountType, ExportRecordOutcome.CREATED, "fp2", postExportVersion = 1, exportedDisplayName = "Modified New"),
        ExportedContactRecord("p3", 103, 103, "lk-103", googleAccount.accountName, googleAccount.accountType, ExportRecordOutcome.CREATED, "fp3", postExportVersion = 1, exportedDisplayName = "Aggregated New"),
        ExportedContactRecord("p4", 999, 999, null, googleAccount.accountName, googleAccount.accountType, ExportRecordOutcome.CREATED, "fp4", postExportVersion = 1, exportedDisplayName = "Missing"),
        ExportedContactRecord("p5", 104, 104, "lk-104", googleAccount.accountName, googleAccount.accountType, ExportRecordOutcome.UPDATED, "fp5", postExportVersion = 2, exportedDisplayName = "PreExisting Updated"),
      ),
    )
    store.recordOperation(op)

    // Expired > 7 days -> ineligible
    val expiredPlan = AndroidExportEngine.evaluateUndoEligibility(
      op,
      gateway.readAllRawContacts(),
      nowEpochMs = op.timestampEpochMs + AndroidExportEngine.UNDO_WINDOW_MS + 1L,
    )
    assertTrue(expiredPlan.isExpired)
    assertTrue(expiredPlan.eligibleRecords.isEmpty())

    // Within 7 days -> ONLY 101 eligible
    val undoRes = exporter.executeSafeUndo(op, nowEpochMs = now)
    assertEquals(1, undoRes.removedCount)
    assertNull(gateway.contacts[101])
    assertNotNull(gateway.contacts[102])
    assertNotNull(gateway.contacts[103])
    assertNotNull(gateway.contacts[104])

    // Device migration invalidates stale device-specific links
    store.invalidateForDeviceMigration("device-2")
    assertTrue(store.state.value.operations.isEmpty())
    assertTrue(store.latestLinkByProfileId().isEmpty())
  }

  // ==================== 6. INTEGRATION WITH AUTO IMPORT ====================

  @Test
  fun integration_exportedContactNotResuggestedInAutoImport_butNewSecondaryNumberIsDiscoverable() = runTest {
    val repo = newRepo()
    val profile = repo.saveProfile(
      PersonProfile(
        id = "int-1",
        name = "Kavita Sharma",
        phone = "+91 98765 43210",
        service = "IAS",
        serviceBatch = "2026",
      ),
    )
    val gateway = FakeAndroidContactsGateway()
    val store = InMemoryExportHistoryStore()
    val exporter = AndroidContactsExporter(repo, gateway, store)
    val preview = AndroidExportEngine.buildPreview(
      profiles = listOf(profile),
      existingRawContacts = emptyList(),
      destination = googleAccount,
      namingPreset = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS,
      customTemplate = "{name} ({service} {batch})",
      fieldSelection = ExportFieldSelection(),
    )
    exporter.executeExport(preview, googleAccount, ExportFieldSelection())
    val exportedRaw = gateway.contacts.values.single()

    // Convert exported Android contact to DeviceContact as Auto Import sees it
    val asDeviceContact = DeviceContact(
      contactId = exportedRaw.contactId.toString(),
      displayName = exportedRaw.displayName,
      phones = exportedRaw.phones.map { it.value },
      emails = exportedRaw.emails.map { it.value },
    )
    val scan1 = AndroidContactImportRules.scanAutoImportCandidates(
      deviceContacts = listOf(asDeviceContact),
      existingProfiles = repo.profiles.value,
      ignoreState = AutoImportIgnoreState(),
    )
    // Exported contact must NOT reappear as a suggestion
    assertTrue(scan1.isEmpty())

    // User adds a genuinely new secondary phone number in Android Contacts -> Auto Import discovers ONLY that new number
    val withNewSecondary = DeviceContact(
      contactId = exportedRaw.contactId.toString(),
      displayName = exportedRaw.displayName,
      phones = exportedRaw.phones.map { it.value } + "9123450000",
      emails = exportedRaw.emails.map { it.value },
    )
    val scan2 = AndroidContactImportRules.scanAutoImportCandidates(
      deviceContacts = listOf(withNewSecondary),
      existingProfiles = repo.profiles.value,
      ignoreState = AutoImportIgnoreState(),
    )
    assertEquals(1, scan2.size)
    assertEquals(listOf("9123450000"), scan2.single().eligibleNewPhones.map { it.value })
  }
}
