package com.nexus.prm.data.conflict

import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactConflictResolutionTest {

  private fun sampleExisting(): ConflictContactSnapshot = ConflictContactSnapshot(
    name = "Rahul School",
    phones = listOf(
      LabeledContactValue("9876543210", "Camp Office", isPrimary = true),
    ),
    emails = listOf(
      LabeledContactValue("rahul.old@example.org", "Personal", isPrimary = true),
    ),
    hasPhoto = true,
    photoBytes = byteArrayOf(1, 2, 3),
    service = "IPS",
    serviceBatch = "2025",
    cadre = "UP",
    designation = "ASP",
    organisation = "State Police",
    category = "Friend",
    tags = listOf("School"),
    groups = listOf("Alumni"),
    otherDetails = "UPSC 2025 Rank 210",
    upscRankLine = "UPSC 2025 Rank 210",
    personalNotes = "School friend from Delhi",
  )

  private fun sampleIncoming(): ConflictContactSnapshot = ConflictContactSnapshot(
    name = "Rahul Kumar",
    formattedExportName = "Rahul Kumar (IAS 2026)",
    phones = listOf(
      LabeledContactValue("+91 98765 43210", "Mobile", isPrimary = true),
      LabeledContactValue("9123456789", "Office", isPrimary = false),
    ),
    emails = listOf(
      LabeledContactValue("rahul.ias@example.gov.in", "Work", isPrimary = true),
    ),
    hasPhoto = true,
    photoBytes = byteArrayOf(9, 8, 7),
    service = "IAS",
    serviceBatch = "2026",
    cadre = "Bihar",
    designation = "Officer Trainee",
    organisation = "LBSNAA",
    category = "Fellow Officer",
    tags = listOf("LBSNAA", "School"),
    groups = listOf("101st FC"),
    otherDetails = "UPSC 2025 Rank 143",
    upscRankLine = "UPSC 2025 Rank 143",
    personalNotes = "Met at LBSNAA",
  )

  @Test
  fun safeDefaults_preserveExistingFieldsPhotosLabelsPrimaryAndNotes_whileCombiningUniqueNumbersEmailsAndTags() {
    val draft = ContactConflictResolutionEngine.createSafeDefaultDraft(
      itemId = "c1",
      mode = ConflictSourceMode.IMPORT_TO_NEXUS,
      existing = sampleExisting(),
      incoming = sampleIncoming(),
    )

    val merged = draft.mergedPreview()
    // Existing populated fields preserved by default
    assertEquals("Rahul School", merged.name)
    assertEquals("IPS", merged.service)
    assertEquals("UP", merged.cadre)
    assertEquals("UPSC 2025 Rank 210", merged.upscRankLine)
    assertEquals("School friend from Delhi", merged.personalNotes)
    assertEquals(PhotoChoice.KEEP_EXISTING, draft.photoChoice)

    // Equivalent +91 98765 43210 deduplicated with 9876543210; custom label & primary preserved; new secondary appended
    assertEquals(2, merged.phones.size)
    assertEquals("9876543210", merged.phones[0].value)
    assertEquals("Camp Office", merged.phones[0].label)
    assertTrue(merged.phones[0].isPrimary)
    assertEquals("9123456789", merged.phones[1].value)
    assertFalse(merged.phones[1].isPrimary)

    // Emails combined without duplicates
    assertEquals(2, merged.emails.size)

    // Tags and groups combined without case-insensitive duplicates
    assertEquals(listOf("School", "LBSNAA"), merged.tags)
    assertEquals(listOf("Alumni", "101st FC"), merged.groups)
  }

  @Test
  fun fieldSelection_nameOptions_customName_primarySwitch_photoSelection_andRemovalGuard() {
    val base = ContactConflictResolutionEngine.createSafeDefaultDraft(
      itemId = "c2",
      mode = ConflictSourceMode.EXPORT_TO_ANDROID,
      existing = sampleExisting(),
      incoming = sampleIncoming(),
    )

    // 1. Formatted export name
    val formatted = base.copy(
      scalarChoices = base.scalarChoices + (ConflictScalarField.NAME to ScalarChoice.USE_FORMATTED_EXPORT),
    )
    assertEquals("Rahul Kumar (IAS 2026)", formatted.mergedPreview().name)

    // 2. Incoming name
    val incomingName = base.copy(
      scalarChoices = base.scalarChoices + (ConflictScalarField.NAME to ScalarChoice.USE_INCOMING),
    )
    assertEquals("Rahul Kumar", incomingName.mergedPreview().name)

    // 3. Custom name
    val customName = base.copy(
      scalarChoices = base.scalarChoices + (ConflictScalarField.NAME to ScalarChoice.CUSTOM),
      customName = "Rahul IAS Bihar",
    )
    assertEquals("Rahul IAS Bihar", customName.mergedPreview().name)

    // 4. Switch primary phone & resolve service/cadre/rank/photo to incoming
    val resolved = customName.copy(
      phones = customName.phones.mapIndexed { idx, p -> p.copy(isPrimary = idx == 1) },
      scalarChoices = customName.scalarChoices + mapOf(
        ConflictScalarField.SERVICE to ScalarChoice.USE_INCOMING,
        ConflictScalarField.CADRE to ScalarChoice.USE_INCOMING,
        ConflictScalarField.UPSC_RANK to ScalarChoice.USE_INCOMING,
      ),
      photoChoice = PhotoChoice.USE_INCOMING,
    )
    val preview = resolved.mergedPreview()
    assertEquals("IAS", preview.service)
    assertEquals("Bihar", preview.cadre)
    assertEquals("UPSC 2025 Rank 143", preview.upscRankLine)
    assertTrue(preview.phones[1].isPrimary)
    assertEquals(9.toByte(), preview.photoBytes?.first())

    // 5. Deselecting an existing phone triggers removal confirmation guard
    assertFalse(resolved.wouldRemoveExistingPhoneOrEmail())
    val removingExisting = resolved.copy(
      phones = resolved.phones.mapIndexed { idx, p -> if (idx == 0) p.copy(selected = false) else p },
    )
    assertTrue(removingExisting.wouldRemoveExistingPhoneOrEmail())
  }

  @Test
  fun bulkRules_applyAcrossMultipleContacts_allowIndividualOverride_andNeverAutoResolveAmbiguousIdentity() {
    val d1 = ContactConflictResolutionEngine.createSafeDefaultDraft(
      itemId = "b1",
      mode = ConflictSourceMode.EXPORT_TO_ANDROID,
      existing = sampleExisting(),
      incoming = sampleIncoming(),
      isAmbiguousIdentity = false,
    )
    val d2 = ContactConflictResolutionEngine.createSafeDefaultDraft(
      itemId = "b2",
      mode = ConflictSourceMode.EXPORT_TO_ANDROID,
      existing = sampleExisting().copy(name = "Ambiguous Match"),
      incoming = sampleIncoming(),
      isAmbiguousIdentity = true,
    )

    // Apply bulk rule USE_INCOMING_NAMES -> updates d1 to formatted export name, leaves ambiguous d2 skipped!
    val afterBulk = ContactConflictResolutionEngine.applyBulkRule(listOf(d1, d2), BulkConflictRule.USE_INCOMING_NAMES)
    assertEquals("Rahul Kumar (IAS 2026)", afterBulk[0].mergedPreview().name)
    assertFalse(afterBulk[0].skipped)
    assertTrue(afterBulk[1].skipped)
    assertEquals("Ambiguous Match", afterBulk[1].mergedPreview().name)

    // Individual override after bulk rule
    val overridden = afterBulk[0].copy(
      scalarChoices = afterBulk[0].scalarChoices + (ConflictScalarField.NAME to ScalarChoice.KEEP_EXISTING),
    )
    assertEquals("Rahul School", overridden.mergedPreview().name)

    // Photo-only addition when existing has no photo defaults to USE_INCOMING automatically
    val noExistingPhoto = ContactConflictResolutionEngine.createSafeDefaultDraft(
      itemId = "b3",
      mode = ConflictSourceMode.IMPORT_TO_NEXUS,
      existing = sampleExisting().copy(hasPhoto = false, photoBytes = null),
      incoming = sampleIncoming(),
    )
    assertEquals(PhotoChoice.USE_INCOMING, noExistingPhoto.photoChoice)
  }

  @Test
  fun profileSnapshot_mapsCorrectlyForSourceLabels() {
    val profile = PersonProfile(
      id = "p1",
      name = "Ananya Roy",
      phone = "9876543210",
      service = "IAS",
      serviceBatch = "2026",
      otherDetails = "UPSC 2025 Rank 42",
      whereWeMet = "LBSNAA",
    )
    val snap = ConflictContactSnapshot.fromProfile(profile, formattedExportName = "Ananya Roy (IAS 2026)")
    assertEquals("Ananya Roy", snap.name)
    assertEquals("Ananya Roy (IAS 2026)", snap.formattedExportName)
    assertEquals("UPSC 2025 Rank 42", snap.upscRankLine)
    assertEquals("LBSNAA", snap.personalNotes)
    assertEquals("Current NexusOS contact", ConflictSourceMode.BACKUP_MERGE_RESTORE.existingLabel)
    assertEquals("Backup photograph", ConflictSourceMode.BACKUP_MERGE_RESTORE.incomingPhotoLabel)
  }
}
