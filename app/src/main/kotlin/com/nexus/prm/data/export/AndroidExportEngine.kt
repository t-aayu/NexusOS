package com.nexus.prm.data.export

import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.roster.RosterImportEngine
import java.security.MessageDigest
import java.util.Locale

object AndroidExportEngine {
  const val UNDO_WINDOW_MS: Long = 7L * 24 * 60 * 60 * 1000L

  fun buildPreview(
    profiles: List<PersonProfile>,
    existingRawContacts: List<ExistingAndroidRawContact>,
    destination: ExportAccountDestination?,
    namingPreset: ExportNamingPreset,
    customTemplate: String,
    fieldSelection: ExportFieldSelection,
    exportLinksByProfileId: Map<String, ExportedContactRecord> = emptyMap(),
    targetGroupId: Long? = null,
  ): List<ExportPreviewItem> {
    // Build O(N) lookup indexes over Android RawContacts
    val rawById = existingRawContacts.associateBy { it.rawContactId }
    val phoneIndex = hashMapOf<String, MutableSet<Long>>()
    val emailIndex = hashMapOf<String, MutableSet<Long>>()
    val nameIndex = hashMapOf<String, MutableSet<Long>>()

    for (raw in existingRawContacts) {
      for (phone in raw.phones) {
        for (variant in RosterImportEngine.canonicalPhoneVariants(phone.value)) {
          phoneIndex.getOrPut(variant) { linkedSetOf() }.add(raw.rawContactId)
        }
      }
      for (email in raw.emails) {
        val norm = DuplicateMatcher.normalizeEmail(email.value)
        if (norm.isNotEmpty()) {
          emailIndex.getOrPut(norm) { linkedSetOf() }.add(raw.rawContactId)
        }
      }
      val normName = normalizeName(raw.displayName)
      if (normName.isNotEmpty()) {
        nameIndex.getOrPut(normName) { linkedSetOf() }.add(raw.rawContactId)
      }
    }

    // Detect two NexusOS profiles sharing a phone number within the same export batch
    val batchPhoneOwners = hashMapOf<String, MutableList<String>>()
    for (profile in profiles) {
      for (phone in profile.allPhoneValues()) {
        for (variant in RosterImportEngine.canonicalPhoneVariants(phone)) {
          batchPhoneOwners.getOrPut(variant) { mutableListOf() }.add(profile.id)
        }
      }
    }

    return profiles.map { profile ->
      val trimmedName = profile.name.trim()
      val proposedName = ContactNamingFormatter.formatDisplayName(profile, namingPreset, customTemplate)
      val proposedNotes = AndroidNotesFormatter.buildNexusNotesSection(profile, fieldSelection)
      val fingerprint = computeFingerprint(profile, fieldSelection, proposedName, proposedNotes)

      if (trimmedName.isEmpty() || proposedName.isBlank()) {
        return@map ExportPreviewItem(
          profile = profile,
          proposedDisplayName = proposedName,
          proposedNotesSection = proposedNotes,
          classification = ExportClassification.INVALID,
          issueMessage = "Contact name is missing.",
          selected = false,
          action = ExportItemAction.SKIP,
          fingerprint = fingerprint,
        )
      }

      val sharedBatchPhones = profile.allPhoneValues().any { phone ->
        RosterImportEngine.canonicalPhoneVariants(phone).any { v ->
          (batchPhoneOwners[v]?.distinct()?.size ?: 0) > 1
        }
      }

      // Priority 1: Previously verified export link
      val previousLink = exportLinksByProfileId[profile.id]
      val linkedRaw = previousLink?.rawContactId?.let { id ->
        val found = rawById[id]
        if (found != null && (destination == null || found.accountKey == destination.accountKey)) {
          found
        } else {
          null
        }
      }

      if (linkedRaw != null) {
        return@map buildComparisonForMatch(
          profile = profile,
          existing = linkedRaw,
          proposedName = proposedName,
          proposedNotes = proposedNotes,
          fingerprint = fingerprint,
          fieldSelection = fieldSelection,
          destination = destination,
          matchReason = "Previously exported contact",
          lastExportedSection = previousLink.exportedNotesSection,
          targetGroupId = targetGroupId,
          forceReview = sharedBatchPhones,
          extraIssue = if (sharedBatchPhones) "Shares a phone number with another selected NexusOS contact" else null,
        )
      }

      // Priority 2: Unique normalized phone match
      val phoneMatchIds = linkedSetOf<Long>()
      if (fieldSelection.includePhones) {
        for (phone in profile.allPhoneValues()) {
          for (variant in RosterImportEngine.canonicalPhoneVariants(phone)) {
            phoneIndex[variant]?.let { phoneMatchIds.addAll(it) }
          }
        }
      }

      // Priority 3: Unique normalized email match
      val emailMatchIds = linkedSetOf<Long>()
      if (fieldSelection.includeEmails) {
        for (email in profile.allEmailValues()) {
          val norm = DuplicateMatcher.normalizeEmail(email)
          if (norm.isNotEmpty()) {
            emailIndex[norm]?.let { emailMatchIds.addAll(it) }
          }
        }
      }

      val combinedIds = linkedSetOf<Long>().apply {
        addAll(phoneMatchIds)
        addAll(emailMatchIds)
      }

      // Partition matches by whether they are in the selected destination account.
      // Ignore read-only RawContacts (e.g. WhatsApp/Telegram) when at least one writable match exists,
      // and collapse duplicate RawContacts sharing the same (accountKey, contactId) so the same person
      // doesn't appear twice under "Choose matching Android contact".
      val allMatched = combinedIds.mapNotNull { rawById[it] }
      val writableMatches = allMatched.filterNot { it.isReadOnly }
      val dedupedMatches = (if (writableMatches.isNotEmpty()) writableMatches else allMatched)
        .distinctBy { it.accountKey to it.contactId }
      val destKey = destination?.accountKey
      val inDestAccount = if (destKey != null) dedupedMatches.filter { it.accountKey == destKey } else dedupedMatches
      val inOtherAccount = if (destKey != null) dedupedMatches.filter { it.accountKey != destKey } else emptyList()

      // If all matches belong to the SAME aggregated Android contact (same contactId) and exactly one
      // writable RawContact is in the selected destination account, match that one cleanly.
      val sameAggregatedContact = dedupedMatches.map { it.contactId }.distinct().size == 1
      val matchedRaws = if (sameAggregatedContact && inDestAccount.size == 1) {
        inDestAccount
      } else {
        dedupedMatches
      }

      if (matchedRaws.size > 1) {
        val reason = when {
          phoneMatchIds.isNotEmpty() && emailMatchIds.isNotEmpty() && phoneMatchIds != emailMatchIds ->
            "Phone and email match different Android contacts"
          inDestAccount.isEmpty() && inOtherAccount.isNotEmpty() ->
            "Matches multiple contacts in other Android accounts"
          else -> "Matches ${matchedRaws.size} Android contacts"
        }
        return@map ExportPreviewItem(
          profile = profile,
          proposedDisplayName = proposedName,
          proposedNotesSection = proposedNotes,
          classification = ExportClassification.AMBIGUOUS,
          candidateRawContacts = matchedRaws,
          matchReason = reason,
          issueMessage = "Select which Android contact to update, or skip.",
          selected = false,
          action = ExportItemAction.SKIP,
          fingerprint = fingerprint,
        )
      }

      if (matchedRaws.size == 1) {
        val match = matchedRaws.single()
        // Matching contact exists in a DIFFERENT account -> never silently write to unrelated account!
        if (destKey != null && match.accountKey != destKey) {
          return@map ExportPreviewItem(
            profile = profile,
            proposedDisplayName = proposedName,
            proposedNotesSection = proposedNotes,
            classification = ExportClassification.CONFLICT,
            matchedRawContact = match,
            candidateRawContacts = listOf(match),
            matchReason = "Matching contact exists in another account (${match.accountName ?: match.accountType ?: "other"})",
            issueMessage = "Existing contact is in a different Android account. Review before exporting.",
            selected = false,
            action = ExportItemAction.SKIP,
            targetRawContactId = match.rawContactId,
            fingerprint = fingerprint,
          )
        }
        val reason = when {
          phoneMatchIds.isNotEmpty() && emailMatchIds.isNotEmpty() -> "Matched by phone and email"
          phoneMatchIds.isNotEmpty() -> "Matched by phone number"
          else -> "Matched by email"
        }
        return@map buildComparisonForMatch(
          profile = profile,
          existing = match,
          proposedName = proposedName,
          proposedNotes = proposedNotes,
          fingerprint = fingerprint,
          fieldSelection = fieldSelection,
          destination = destination,
          matchReason = reason,
          lastExportedSection = previousLink?.exportedNotesSection,
          targetGroupId = targetGroupId,
          forceReview = sharedBatchPhones,
          extraIssue = if (sharedBatchPhones) "Shares a phone number with another selected NexusOS contact" else null,
        )
      }

      // Priority 4: Name similarity as suggestion for manual review ONLY (never auto-merge!)
      val normName = normalizeName(profile.name)
      val nameMatchIds = if (normName.isNotEmpty()) nameIndex[normName].orEmpty() else emptySet()
      if (nameMatchIds.isNotEmpty()) {
        val nameCandidates = nameMatchIds.mapNotNull { rawById[it] }
        return@map ExportPreviewItem(
          profile = profile,
          proposedDisplayName = proposedName,
          proposedNotesSection = proposedNotes,
          classification = ExportClassification.AMBIGUOUS,
          matchedRawContact = nameCandidates.firstOrNull(),
          candidateRawContacts = nameCandidates,
          matchReason = "Similar name in Android Contacts (different numbers)",
          issueMessage = "Possible name match — never auto-merged by name alone. Choose to create new, update, or skip.",
          selected = false,
          action = ExportItemAction.SKIP,
          fingerprint = fingerprint,
        )
      }

      if (sharedBatchPhones) {
        return@map ExportPreviewItem(
          profile = profile,
          proposedDisplayName = proposedName,
          proposedNotesSection = proposedNotes,
          classification = ExportClassification.CONFLICT,
          matchReason = "Shared phone number in selection",
          issueMessage = "Another selected NexusOS contact shares this phone number.",
          selected = false,
          action = ExportItemAction.SKIP,
          fingerprint = fingerprint,
        )
      }

      ExportPreviewItem(
        profile = profile,
        proposedDisplayName = proposedName,
        proposedNotesSection = proposedNotes,
        classification = ExportClassification.NEW,
        phonesToAdd = if (fieldSelection.includePhones) profile.resolvedPhones() else emptyList(),
        emailsToAdd = if (fieldSelection.includeEmails) profile.resolvedEmails() else emptyList(),
        willAddPhoto = fieldSelection.includePhoto && !profile.photoFileName.isNullOrBlank(),
        selected = true,
        action = ExportItemAction.CREATE_NEW,
        fingerprint = fingerprint,
      )
    }
  }

  private fun buildComparisonForMatch(
    profile: PersonProfile,
    existing: ExistingAndroidRawContact,
    proposedName: String,
    proposedNotes: String?,
    fingerprint: String,
    fieldSelection: ExportFieldSelection,
    destination: ExportAccountDestination?,
    matchReason: String,
    lastExportedSection: String?,
    targetGroupId: Long?,
    forceReview: Boolean = false,
    extraIssue: String? = null,
  ): ExportPreviewItem {
    if (existing.isReadOnly) {
      return ExportPreviewItem(
        profile = profile,
        proposedDisplayName = proposedName,
        proposedNotesSection = proposedNotes,
        classification = ExportClassification.READ_ONLY,
        matchedRawContact = existing,
        candidateRawContacts = listOf(existing),
        matchReason = matchReason,
        issueMessage = "This Android contact is read-only and cannot be modified.",
        selected = false,
        action = ExportItemAction.SKIP,
        targetRawContactId = existing.rawContactId,
        fingerprint = fingerprint,
      )
    }

    val differences = mutableListOf<ExportFieldDifference>()
    var hasSafeAdditions = false

    // Name: preserve existing customised Android contact name by default; flag difference for review
    val existingName = existing.displayName.trim()
    if (existingName.isNotEmpty() && !existingName.equals(proposedName, ignoreCase = true) &&
      !existingName.equals(profile.name.trim(), ignoreCase = true)
    ) {
      differences += ExportFieldDifference(
        field = ExportConflictField.NAME,
        existingValue = existingName,
        incomingValue = proposedName,
      )
    }

    // Organisation & Designation
    val currentPosting = profile.currentPosting()
    val incomingOrg = if (fieldSelection.includeOrganisation) {
      currentPosting?.organisation?.trim()?.takeIf { it.isNotEmpty() } ?: profile.organisation.trim()
    } else ""
    val incomingDesig = if (fieldSelection.includeDesignation) {
      currentPosting?.designation?.trim()?.takeIf { it.isNotEmpty() } ?: profile.designation.trim()
    } else ""

    if (incomingOrg.isNotEmpty()) {
      val existingOrg = existing.organisation.trim()
      if (existingOrg.isEmpty()) {
        hasSafeAdditions = true
      } else if (!existingOrg.equals(incomingOrg, ignoreCase = true)) {
        differences += ExportFieldDifference(ExportConflictField.ORGANISATION, existingOrg, incomingOrg)
      }
    }
    if (incomingDesig.isNotEmpty()) {
      val existingDesig = existing.designation.trim()
      if (existingDesig.isEmpty()) {
        hasSafeAdditions = true
      } else if (!existingDesig.equals(incomingDesig, ignoreCase = true)) {
        differences += ExportFieldDifference(ExportConflictField.DESIGNATION, existingDesig, incomingDesig)
      }
    }

    // Missing phone numbers
    val phonesToAdd = if (fieldSelection.includePhones) {
      profile.resolvedPhones().filter { incoming ->
        existing.phones.none { RosterImportEngine.phonesMatch(it.value, incoming.value) }
      }
    } else {
      emptyList()
    }
    if (phonesToAdd.isNotEmpty()) hasSafeAdditions = true

    // Missing emails
    val existingEmailsNorm = existing.emails.map { DuplicateMatcher.normalizeEmail(it.value) }.toSet()
    val emailsToAdd = if (fieldSelection.includeEmails) {
      profile.resolvedEmails().filter { DuplicateMatcher.normalizeEmail(it.value) !in existingEmailsNorm }
    } else {
      emptyList()
    }
    if (emailsToAdd.isNotEmpty()) hasSafeAdditions = true

    // Notes analysis
    val notesAnalysis = AndroidNotesFormatter.analyzeNotesMerge(
      existingNotes = existing.notes,
      incomingNexusSection = proposedNotes,
      lastExportedSection = lastExportedSection,
    )
    when (notesAnalysis.status) {
      AndroidNotesFormatter.NotesMergeStatus.APPEND_NEW_SECTION,
      AndroidNotesFormatter.NotesMergeStatus.UPDATE_UNMODIFIED_SECTION,
      -> hasSafeAdditions = true
      AndroidNotesFormatter.NotesMergeStatus.CONFLICT_MANUALLY_EDITED -> {
        differences += ExportFieldDifference(
          field = ExportConflictField.NOTES,
          existingValue = notesAnalysis.existingSection.orEmpty(),
          incomingValue = proposedNotes.orEmpty(),
        )
      }
      AndroidNotesFormatter.NotesMergeStatus.NO_CHANGE -> Unit
    }

    // Photo: add if missing, preserve if existing
    val incomingHasPhoto = fieldSelection.includePhoto && !profile.photoFileName.isNullOrBlank()
    val willAddPhoto = !existing.hasPhoto && incomingHasPhoto
    val hasPhotoConflict = existing.hasPhoto && incomingHasPhoto
    if (willAddPhoto) hasSafeAdditions = true

    // Group assignment
    if (targetGroupId != null && targetGroupId !in existing.groupIds) {
      hasSafeAdditions = true
    }

    val defaultChoices = buildMap<ExportConflictField, ExportFieldChoice> {
      if (hasPhotoConflict) put(ExportConflictField.PHOTO, ExportFieldChoice.KEEP_EXISTING)
      // Preserve customised Android contact name by default when there are safe additions
      if (differences.any { it.field == ExportConflictField.NAME } && differences.size == 1 && !forceReview) {
        put(ExportConflictField.NAME, ExportFieldChoice.KEEP_EXISTING)
      }
    }

    val hasUnresolvedNonNameDiff = differences.any { it.field != ExportConflictField.NAME }
    val classification = when {
      forceReview || hasUnresolvedNonNameDiff -> ExportClassification.CONFLICT
      differences.any { it.field == ExportConflictField.NAME } && !hasSafeAdditions -> ExportClassification.CONFLICT
      hasSafeAdditions -> ExportClassification.SAFE_UPDATE
      else -> ExportClassification.ALREADY_SAVED
    }

    val defaultSelected = classification == ExportClassification.SAFE_UPDATE
    val defaultAction = when (classification) {
      ExportClassification.SAFE_UPDATE -> ExportItemAction.UPDATE_EXISTING
      else -> ExportItemAction.SKIP
    }

    return ExportPreviewItem(
      profile = profile,
      proposedDisplayName = proposedName,
      proposedNotesSection = proposedNotes,
      classification = classification,
      matchedRawContact = existing,
      candidateRawContacts = listOf(existing),
      matchReason = matchReason,
      differences = differences,
      phonesToAdd = phonesToAdd,
      emailsToAdd = emailsToAdd,
      willAddPhoto = willAddPhoto,
      hasPhotoConflict = hasPhotoConflict,
      issueMessage = extraIssue,
      selected = defaultSelected,
      action = defaultAction,
      targetRawContactId = existing.rawContactId,
      fieldChoices = defaultChoices,
      fingerprint = fingerprint,
    )
  }

  fun applyBulkConflictAction(
    items: List<ExportPreviewItem>,
    keepExistingAndAddMissing: Boolean,
    skipAll: Boolean,
  ): List<ExportPreviewItem> {
    return items.map { item ->
      when (item.classification) {
        ExportClassification.CONFLICT -> {
          if (skipAll) {
            item.copy(selected = false, action = ExportItemAction.SKIP)
          } else if (keepExistingAndAddMissing && item.matchedRawContact != null) {
            val choices = item.differences.associate { it.field to ExportFieldChoice.KEEP_EXISTING } +
              if (item.hasPhotoConflict) mapOf(ExportConflictField.PHOTO to ExportFieldChoice.KEEP_EXISTING) else emptyMap()
            val hasMissing = item.phonesToAdd.isNotEmpty() ||
              item.emailsToAdd.isNotEmpty() ||
              item.willAddPhoto ||
              (item.proposedNotesSection != null && item.differences.none { it.field == ExportConflictField.NOTES })
            item.copy(
              fieldChoices = choices,
              action = if (hasMissing) ExportItemAction.UPDATE_EXISTING else ExportItemAction.SKIP,
              selected = hasMissing,
            )
          } else {
            item
          }
        }
        ExportClassification.AMBIGUOUS -> {
          if (skipAll) item.copy(selected = false, action = ExportItemAction.SKIP) else item
        }
        else -> item
      }
    }
  }

  fun evaluateContactStatus(
    profile: PersonProfile,
    rawContacts: List<ExistingAndroidRawContact>,
    previousLink: ExportedContactRecord?,
    hasReadPermission: Boolean,
    namingPreset: ExportNamingPreset = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS,
    customTemplate: String = namingPreset.template,
    defaultFieldSelection: ExportFieldSelection = ExportFieldSelection(),
  ): ContactAndroidStatusInfo {
    if (!hasReadPermission) {
      return ContactAndroidStatusInfo(ContactAndroidSyncStatus.UNAVAILABLE)
    }
    val rawById = rawContacts.associateBy { it.rawContactId }
    val linked = previousLink?.rawContactId?.let { rawById[it] }
    if (previousLink != null && previousLink.rawContactId != null && linked == null) {
      return ContactAndroidStatusInfo(ContactAndroidSyncStatus.NO_LONGER_FOUND)
    }

    if (linked != null) {
      val proposedName = ContactNamingFormatter.formatDisplayName(profile, namingPreset, customTemplate)
      val proposedNotes = AndroidNotesFormatter.buildNexusNotesSection(profile, defaultFieldSelection)
      val currentFp = computeFingerprint(profile, defaultFieldSelection, proposedName, proposedNotes)
      val status = if (currentFp != previousLink.fingerprint) {
        ContactAndroidSyncStatus.UPDATES_AVAILABLE
      } else {
        ContactAndroidSyncStatus.PREVIOUSLY_EXPORTED
      }
      return ContactAndroidStatusInfo(
        status = status,
        matchedContactId = linked.contactId,
        matchedLookupKey = linked.lookupKey,
        matchedRawContactId = linked.rawContactId,
      )
    }

    val matchedByPhoneOrEmail = rawContacts.filter { raw ->
      val phoneMatch = profile.allPhoneValues().any { p ->
        raw.phones.any { RosterImportEngine.phonesMatch(p, it.value) }
      }
      val emailMatch = profile.allEmailValues().any { e ->
        val norm = DuplicateMatcher.normalizeEmail(e)
        norm.isNotEmpty() && raw.emails.any { DuplicateMatcher.normalizeEmail(it.value) == norm }
      }
      phoneMatch || emailMatch
    }

    return when {
      matchedByPhoneOrEmail.isEmpty() -> ContactAndroidStatusInfo(ContactAndroidSyncStatus.ONLY_IN_NEXUS)
      matchedByPhoneOrEmail.size == 1 -> {
        val m = matchedByPhoneOrEmail.single()
        ContactAndroidStatusInfo(
          status = ContactAndroidSyncStatus.SAVED_IN_ANDROID,
          matchedContactId = m.contactId,
          matchedLookupKey = m.lookupKey,
          matchedRawContactId = m.rawContactId,
        )
      }
      else -> ContactAndroidStatusInfo(ContactAndroidSyncStatus.MULTIPLE_MATCHES)
    }
  }

  fun evaluateUndoEligibility(
    operation: ExportHistoryOperation,
    currentRawContacts: List<ExistingAndroidRawContact>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): UndoEligibilityPlan {
    val isExpired = (nowEpochMs - operation.timestampEpochMs) > UNDO_WINDOW_MS
    if (isExpired || operation.undoneAtEpochMs != null) {
      return UndoEligibilityPlan(
        eligibleRecords = emptyList(),
        modifiedOrPreservedCount = 0,
        updatedNotRevertedCount = operation.records.count { it.outcome == ExportRecordOutcome.UPDATED },
        unverifiableOrMissingCount = 0,
        isExpired = isExpired,
      )
    }

    val rawById = currentRawContacts.associateBy { it.rawContactId }
    val eligible = mutableListOf<ExportedContactRecord>()
    var modified = 0
    var updatedNotReverted = 0
    var unverifiable = 0

    for (rec in operation.records) {
      when (rec.outcome) {
        ExportRecordOutcome.UPDATED -> updatedNotReverted++
        ExportRecordOutcome.CREATED -> {
          val rawId = rec.rawContactId
          if (rawId == null) {
            unverifiable++
            continue
          }
          val current = rawById[rawId]
          if (current == null) {
            unverifiable++
            continue
          }
          val sameAccount = current.accountName == rec.accountName && current.accountType == rec.accountType
          val unchangedVersion = current.version == rec.postExportVersion
          val unchangedName = rec.exportedDisplayName.isBlank() ||
            current.displayName.trim() == rec.exportedDisplayName.trim()
          val safeAggregation = current.linkedRawContactCount <= 1 && !current.isReadOnly

          if (sameAccount && unchangedVersion && unchangedName && safeAggregation) {
            eligible += rec
          } else {
            modified++
          }
        }
        else -> Unit
      }
    }

    return UndoEligibilityPlan(
      eligibleRecords = eligible,
      modifiedOrPreservedCount = modified,
      updatedNotRevertedCount = updatedNotReverted,
      unverifiableOrMissingCount = unverifiable,
      isExpired = false,
    )
  }

  fun computeFingerprint(
    profile: PersonProfile,
    fieldSelection: ExportFieldSelection,
    proposedDisplayName: String,
    proposedNotesSection: String?,
  ): String {
    val payload = buildString {
      append(proposedDisplayName)
      append('|')
      if (fieldSelection.includePhones) append(profile.allPhoneValues().joinToString(","))
      append('|')
      if (fieldSelection.includeEmails) append(profile.allEmailValues().joinToString(","))
      append('|')
      if (fieldSelection.includeOrganisation) append(profile.organisation.trim())
      append('|')
      if (fieldSelection.includeDesignation) append(profile.designation.trim())
      append('|')
      append(proposedNotesSection.orEmpty())
      append('|')
      if (fieldSelection.includePhoto) append(profile.photoFileName.orEmpty())
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(payload.encodeToByteArray())
    return digest.take(12).joinToString("") { "%02x".format(it) }
  }

  private fun normalizeName(raw: String): String =
    raw.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
}
