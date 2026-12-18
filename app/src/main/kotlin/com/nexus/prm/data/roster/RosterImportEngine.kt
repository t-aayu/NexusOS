package com.nexus.prm.data.roster

import com.nexus.prm.data.AndroidContactImportRules
import com.nexus.prm.data.DirectorySearch
import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonCategory
import com.nexus.prm.data.PersonProfile
import java.util.Locale
import java.util.UUID

object RosterImportEngine {

  /**
   * Builds canonical phone variants for matching while preserving international & Bhutanese numbers:
   * - Indian numbers (+91 9876543210, 9876543210, 09876543210) share variants.
   * - International numbers starting with '+' (other than +91) or Bhutanese 8-digit numbers
   *   are never prefixed with +91 and never stripped to arbitrary trailing digits.
   */
  fun canonicalPhoneVariants(raw: String): Set<String> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptySet()
    val digits = DuplicateMatcher.normalizePhone(trimmed)
    if (digits.isEmpty()) return emptySet()

    // Explicit non-Indian international number (+<cc>...): keep exact digits only.
    if (trimmed.startsWith("+") && !(digits.length == 12 && digits.startsWith("91"))) {
      return setOf(digits)
    }
    if (trimmed.startsWith("00") && digits.length > 2) {
      val without00 = digits.drop(2)
      return if (without00.length == 12 && without00.startsWith("91")) {
        setOf(without00, without00.substring(2))
      } else {
        setOf(without00)
      }
    }
    return AndroidContactImportRules.canonicalPhoneVariants(trimmed)
  }

  fun phonesMatch(a: String, b: String): Boolean {
    val va = canonicalPhoneVariants(a)
    if (va.isEmpty()) return false
    val vb = canonicalPhoneVariants(b)
    return va.any { it in vb }
  }

  fun buildPreview(
    incomingContacts: List<ParsedRosterContact>,
    existingProfiles: List<PersonProfile>,
    bulkOptions: RosterBulkOptions = RosterBulkOptions(),
  ): List<RosterPreviewItem> {
    // O(N) in-memory lookup indexes over existing Nexus profiles
    val profileById = existingProfiles.associateBy { it.id }
    val phoneIndex = hashMapOf<String, MutableSet<String>>()
    val emailIndex = hashMapOf<String, MutableSet<String>>()
    val nameServiceIndex = hashMapOf<String, MutableSet<String>>()

    for (profile in existingProfiles) {
      for (phone in profile.allPhoneValues()) {
        for (variant in canonicalPhoneVariants(phone)) {
          phoneIndex.getOrPut(variant) { linkedSetOf() }.add(profile.id)
        }
      }
      for (email in profile.allEmailValues()) {
        val norm = DuplicateMatcher.normalizeEmail(email)
        if (norm.isNotEmpty()) {
          emailIndex.getOrPut(norm) { linkedSetOf() }.add(profile.id)
        }
      }
      val nameKey = normalizeNameServiceKey(profile.name, profile.service)
      if (nameKey != null) {
        nameServiceIndex.getOrPut(nameKey) { linkedSetOf() }.add(profile.id)
      }
    }

    // Track in-file duplicates so repeated rows within the same roster never create duplicate profiles.
    val rosterPhoneSeen = hashMapOf<String, Int>()
    val rosterEmailSeen = hashMapOf<String, Int>()

    return incomingContacts.map { incoming ->
      if (incoming.invalidReason != null) {
        return@map RosterPreviewItem(
          incoming = incoming,
          classification = RosterContactClassification.INVALID,
          issueMessage = incoming.invalidReason,
          selected = false,
          action = RosterItemAction.SKIP,
        )
      }

      // Check in-file duplicates first
      var inFileDuplicateOf: Int? = null
      for (phone in incoming.phones) {
        for (variant in canonicalPhoneVariants(phone)) {
          val prev = rosterPhoneSeen[variant]
          if (prev != null && inFileDuplicateOf == null) {
            inFileDuplicateOf = prev
          }
        }
      }
      if (inFileDuplicateOf == null) {
        for (email in incoming.emails) {
          val norm = DuplicateMatcher.normalizeEmail(email)
          if (norm.isNotEmpty()) {
            val prev = rosterEmailSeen[norm]
            if (prev != null && inFileDuplicateOf == null) {
              inFileDuplicateOf = prev
            }
          }
        }
      }

      // Register this row's identifiers in in-file index
      for (phone in incoming.phones) {
        for (variant in canonicalPhoneVariants(phone)) {
          rosterPhoneSeen.putIfAbsent(variant, incoming.index)
        }
      }
      for (email in incoming.emails) {
        val norm = DuplicateMatcher.normalizeEmail(email)
        if (norm.isNotEmpty()) {
          rosterEmailSeen.putIfAbsent(norm, incoming.index)
        }
      }

      if (inFileDuplicateOf != null) {
        return@map RosterPreviewItem(
          incoming = incoming,
          classification = RosterContactClassification.CONFLICT,
          duplicateWithinRosterOfIndex = inFileDuplicateOf,
          matchReason = "Duplicate of row ${inFileDuplicateOf + 1} in this roster",
          issueMessage = "Duplicate entry within the incoming roster (matches row ${inFileDuplicateOf + 1}).",
          selected = false,
          action = RosterItemAction.SKIP,
        )
      }

      // Match against existing NexusOS profiles (Priority: 1. Phone, 2. Email, 3. Name + Service possible match)
      val phoneMatchIds = linkedSetOf<String>()
      for (phone in incoming.phones) {
        for (variant in canonicalPhoneVariants(phone)) {
          phoneIndex[variant]?.let { phoneMatchIds.addAll(it) }
        }
      }

      val emailMatchIds = linkedSetOf<String>()
      for (email in incoming.emails) {
        val norm = DuplicateMatcher.normalizeEmail(email)
        if (norm.isNotEmpty()) {
          emailIndex[norm]?.let { emailMatchIds.addAll(it) }
        }
      }

      val combinedIdentifierIds = linkedSetOf<String>().apply {
        addAll(phoneMatchIds)
        addAll(emailMatchIds)
      }

      // Case 1: Multiple existing profiles match (e.g. phone matches A, email matches B, or phone matches 2 profiles)
      if (combinedIdentifierIds.size > 1) {
        val candidates = combinedIdentifierIds.mapNotNull { profileById[it] }
        return@map RosterPreviewItem(
          incoming = incoming,
          classification = RosterContactClassification.AMBIGUOUS,
          candidateProfiles = candidates,
          matchReason = if (phoneMatchIds.isNotEmpty() && emailMatchIds.isNotEmpty() && phoneMatchIds != emailMatchIds) {
            "Phone and email match different existing contacts"
          } else {
            "Matches ${candidates.size} existing contacts"
          },
          issueMessage = "Select which existing contact to update, or skip.",
          selected = false,
          action = RosterItemAction.SKIP,
        )
      }

      // Case 2: Unique phone or unique email match
      if (combinedIdentifierIds.size == 1) {
        val matched = profileById[combinedIdentifierIds.single()]!!
        val reason = when {
          phoneMatchIds.isNotEmpty() && emailMatchIds.isNotEmpty() -> "Matched by phone and email"
          phoneMatchIds.isNotEmpty() -> "Matched by phone number"
          else -> "Matched by email"
        }
        return@map buildComparisonItem(
          incoming = incoming,
          existing = matched,
          matchReason = reason,
          bulkOptions = bulkOptions,
          phoneIndex = phoneIndex,
        )
      }

      // Case 3: No phone/email match -> check name + service similarity as possible match ONLY (never auto-merge)
      val nameKey = normalizeNameServiceKey(incoming.name, incoming.service)
      val possibleIds = nameKey?.let { nameServiceIndex[it] }.orEmpty()
      if (possibleIds.isNotEmpty()) {
        val candidates = possibleIds.mapNotNull { profileById[it] }
        val first = candidates.first()
        return@map if (candidates.size == 1) {
          buildComparisonItem(
            incoming = incoming,
            existing = first,
            matchReason = "Possible match by name and service (manual review required)",
            bulkOptions = bulkOptions,
            phoneIndex = phoneIndex,
            forceConflict = true,
          )
        } else {
          RosterPreviewItem(
            incoming = incoming,
            classification = RosterContactClassification.AMBIGUOUS,
            candidateProfiles = candidates,
            matchReason = "Possible name & service match with ${candidates.size} contacts",
            issueMessage = "Manual review required — never auto-merged by name alone.",
            selected = false,
            action = RosterItemAction.SKIP,
          )
        }
      }

      // Case 4: New contact (check uncertain phone warnings)
      val hasPhoneWarning = incoming.phoneWarnings.isNotEmpty()
      if (hasPhoneWarning) {
        return@map RosterPreviewItem(
          incoming = incoming,
          classification = RosterContactClassification.CONFLICT,
          matchReason = "Uncertain phone format",
          issueMessage = incoming.phoneWarnings.joinToString("; "),
          selected = false,
          action = RosterItemAction.CREATE_NEW,
        )
      }

      val incomingRank = extractUpscRankLines(effectiveIncomingForNew(incoming, bulkOptions).otherDetails).firstOrNull()
      RosterPreviewItem(
        incoming = incoming,
        classification = RosterContactClassification.NEW,
        rankPreviewLine = incomingRank?.rawLine,
        rankStatus = if (incomingRank != null) RosterRankStatus.ADDED else null,
        willAddPhoto = bulkOptions.importPhotos && incoming.photoStatus == RosterPhotoStatus.AVAILABLE,
        selected = true,
        action = RosterItemAction.CREATE_NEW,
      )
    }
  }

  fun buildComparisonItem(
    incoming: ParsedRosterContact,
    existing: PersonProfile,
    matchReason: String,
    bulkOptions: RosterBulkOptions,
    phoneIndex: Map<String, Set<String>> = emptyMap(),
    forceConflict: Boolean = false,
  ): RosterPreviewItem {
    val existingMigrated = existing.migrateLegacyTrainingFieldsToOtherDetails()
    val effectiveIncoming = applyBulkDefaultsToIncoming(incoming, bulkOptions)

    val differences = mutableListOf<FieldDifference>()
    var hasSafeAdditions = false

    fun checkField(
      field: RosterConflictField,
      existingVal: String,
      incomingVal: String,
      caseInsensitiveEqual: Boolean = true,
    ) {
      val e = existingVal.trim()
      val i = incomingVal.trim()
      if (i.isEmpty()) return
      if (e.isEmpty()) {
        if (bulkOptions.fillMissingInfo) hasSafeAdditions = true
      } else {
        val equal = if (caseInsensitiveEqual) e.equals(i, ignoreCase = true) else e == i
        if (!equal) {
          differences += FieldDifference(field = field, existingValue = e, incomingValue = i)
        }
      }
    }

    checkField(RosterConflictField.NAME, existingMigrated.name, effectiveIncoming.name)
    checkField(RosterConflictField.SERVICE, existingMigrated.service, effectiveIncoming.service)
    checkField(RosterConflictField.SERVICE_BATCH, existingMigrated.serviceBatch, effectiveIncoming.serviceBatch)
    checkField(RosterConflictField.CADRE, existingMigrated.cadre, effectiveIncoming.cadre)
    checkField(RosterConflictField.DESIGNATION, existingMigrated.designation, effectiveIncoming.designation)
    checkField(RosterConflictField.ORGANISATION, existingMigrated.organisation, effectiveIncoming.organisation)
    checkField(RosterConflictField.CATEGORY, existingMigrated.categoryLabel().orEmpty(), effectiveIncoming.category)

    // Additional phone numbers (also verify they don't belong to a DIFFERENT profile!)
    val existingPhones = existingMigrated.allPhoneValues()
    val newPhones = mutableListOf<String>()
    var crossProfilePhoneConflict = false
    for (phone in effectiveIncoming.phones) {
      val alreadyOnExisting = existingPhones.any { phonesMatch(it, phone) }
      if (!alreadyOnExisting && newPhones.none { phonesMatch(it, phone) }) {
        val owners = canonicalPhoneVariants(phone)
          .flatMap { phoneIndex[it].orEmpty() }
          .toSet()
        if (owners.any { it != existingMigrated.id }) {
          crossProfilePhoneConflict = true
        } else {
          newPhones += phone
        }
      }
    }
    if (newPhones.isNotEmpty() && bulkOptions.fillMissingInfo) {
      hasSafeAdditions = true
    }

    // Additional emails
    val existingEmails = existingMigrated.allEmailValues().map(DuplicateMatcher::normalizeEmail).toSet()
    val newEmails = effectiveIncoming.emails.filter { email ->
      val norm = DuplicateMatcher.normalizeEmail(email)
      norm.isNotEmpty() && norm !in existingEmails
    }.distinctBy(DuplicateMatcher::normalizeEmail)
    if (newEmails.isNotEmpty() && bulkOptions.fillMissingInfo) {
      hasSafeAdditions = true
    }

    // Additional tags
    val existingTagsLower = existingMigrated.tags.map { it.lowercase(Locale.ROOT) }.toSet()
    val newTags = effectiveIncoming.tags.filter { it.lowercase(Locale.ROOT) !in existingTagsLower }
    if (newTags.isNotEmpty() && bulkOptions.fillMissingInfo) {
      hasSafeAdditions = true
    }

    // Foundation Course batch / training group / other details / UPSC rank lines (exact line-level comparison)
    val otherMergePlan = analyzeOtherDetailsMerge(
      existingOtherDetails = existingMigrated.otherDetails,
      fcBatch = effectiveIncoming.fcBatch,
      trainingGroup = effectiveIncoming.trainingGroup,
      incomingOtherDetails = effectiveIncoming.otherDetails,
    )
    val otherLinesToAdd = otherMergePlan.linesToAppend
    if (otherLinesToAdd.isNotEmpty() && bulkOptions.fillMissingInfo) {
      hasSafeAdditions = true
    }
    otherMergePlan.rankConflicts.forEach { conflict ->
      differences += FieldDifference(
        field = RosterConflictField.UPSC_RANK,
        existingValue = conflict.existing.rawLine,
        incomingValue = conflict.incoming.rawLine,
      )
    }

    val existingRanks = extractUpscRankLines(existingMigrated.otherDetails)
    val incomingRanks = extractUpscRankLines(effectiveIncoming.otherDetails)
    val primaryRankLine = incomingRanks.firstOrNull()?.rawLine ?: existingRanks.firstOrNull()?.rawLine
    val rankStatus = when {
      otherMergePlan.rankConflicts.isNotEmpty() -> RosterRankStatus.CONFLICT
      incomingRanks.any { inc -> existingRanks.none { it.year == inc.year } } ->
        if (bulkOptions.fillMissingInfo) RosterRankStatus.ADDED else RosterRankStatus.SKIPPED
      incomingRanks.isNotEmpty() -> RosterRankStatus.SKIPPED
      existingRanks.isNotEmpty() -> RosterRankStatus.PRESERVED
      else -> null
    }

    // Photo handling: preserve existing photo by default; add if missing
    val existingHasPhoto = !existingMigrated.photoFileName.isNullOrBlank()
    val incomingHasPhoto = bulkOptions.importPhotos && incoming.photoStatus == RosterPhotoStatus.AVAILABLE
    val willAddPhoto = !existingHasPhoto && incomingHasPhoto
    val hasPhotoConflict = existingHasPhoto && incomingHasPhoto
    if (willAddPhoto) {
      hasSafeAdditions = true
    }

    val hasPhoneWarnings = incoming.phoneWarnings.isNotEmpty()
    val isConflict = forceConflict || crossProfilePhoneConflict || differences.isNotEmpty() || hasPhoneWarnings

    val classification = when {
      crossProfilePhoneConflict -> RosterContactClassification.AMBIGUOUS
      isConflict -> RosterContactClassification.CONFLICT
      hasSafeAdditions -> RosterContactClassification.SAFE_UPDATE
      else -> RosterContactClassification.UP_TO_DATE
    }

    val defaultSelected = classification == RosterContactClassification.SAFE_UPDATE
    val defaultAction = when (classification) {
      RosterContactClassification.SAFE_UPDATE -> RosterItemAction.MERGE
      RosterContactClassification.CONFLICT -> RosterItemAction.SKIP
      RosterContactClassification.AMBIGUOUS -> RosterItemAction.SKIP
      RosterContactClassification.UP_TO_DATE -> RosterItemAction.SKIP
      else -> RosterItemAction.SKIP
    }

    val issueMsg = buildList {
      if (crossProfilePhoneConflict) add("An additional phone number belongs to another existing contact")
      if (hasPhoneWarnings) addAll(incoming.phoneWarnings)
      if (forceConflict) add("Matched only by name and service — review before merging")
    }.joinToString("; ").takeIf { it.isNotEmpty() }

    return RosterPreviewItem(
      incoming = incoming,
      classification = classification,
      matchedProfile = existingMigrated,
      candidateProfiles = listOf(existingMigrated),
      matchReason = matchReason,
      differences = differences,
      newPhonesToAdd = newPhones,
      newEmailsToAdd = newEmails,
      newTagsToAdd = newTags,
      otherDetailsLinesToAdd = otherLinesToAdd,
      rankPreviewLine = primaryRankLine,
      rankStatus = rankStatus,
      willAddPhoto = willAddPhoto,
      hasPhotoConflict = hasPhotoConflict,
      issueMessage = issueMsg,
      selected = defaultSelected,
      action = defaultAction,
      targetProfileId = existingMigrated.id,
      fieldChoices = if (hasPhotoConflict) {
        mapOf(RosterConflictField.PHOTO to FieldChoice.KEEP_EXISTING)
      } else {
        emptyMap()
      },
    )
  }

  /**
   * Builds the final list of atomic commit operations for all selected & eligible items,
   * revalidating against the latest existing profiles right before commit.
   */
  fun buildCommitOperations(
    previewItems: List<RosterPreviewItem>,
    latestProfiles: List<PersonProfile>,
    bulkOptions: RosterBulkOptions,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): List<RosterCommitOperation> {
    val latestById = latestProfiles.associateBy { it.id }
    val operations = mutableListOf<RosterCommitOperation>()

    for (item in previewItems) {
      if (!item.selected) continue
      if (item.classification == RosterContactClassification.INVALID ||
        item.classification == RosterContactClassification.UP_TO_DATE
      ) {
        continue
      }
      if (item.hasUnresolvedConflict) continue

      val effectiveIncoming = applyBulkDefaultsToIncoming(item.incoming, bulkOptions)

      when (item.action) {
        RosterItemAction.SKIP -> continue
        RosterItemAction.CREATE_NEW, RosterItemAction.IMPORT_SEPARATE -> {
          if (item.action == RosterItemAction.IMPORT_SEPARATE &&
            item.matchedProfile != null &&
            !item.separateImportConfirmed
          ) {
            continue
          }
          val profile = buildNewProfile(
            incoming = effectiveIncoming,
            existingProfiles = latestProfiles,
            nowEpochMs = nowEpochMs,
          )
          val photoFile = if (bulkOptions.importPhotos && item.incoming.photoStatus == RosterPhotoStatus.AVAILABLE) {
            item.incoming.photoFile
          } else {
            null
          }
          operations += RosterCommitOperation(
            rowKey = item.incoming.rowKey,
            existingProfileId = null,
            profile = profile,
            photoFileToImport = photoFile,
            replaceExistingPhoto = false,
            isNew = true,
          )
        }
        RosterItemAction.MERGE -> {
          val targetId = item.targetProfileId ?: item.matchedProfile?.id ?: continue
          val latestExisting = latestById[targetId]?.migrateLegacyTrainingFieldsToOtherDetails() ?: continue

          val mergedBase = mergeIntoExistingProfile(
            existing = latestExisting,
            incoming = effectiveIncoming,
            fieldChoices = item.fieldChoices,
            bulkOptions = bulkOptions,
            allProfiles = latestProfiles,
          )
          val merged = if (!item.customName.isNullOrBlank()) {
            mergedBase.copy(name = item.customName.trim())
          } else {
            mergedBase
          }

          val existingHasPhoto = !latestExisting.photoFileName.isNullOrBlank()
          val incomingPhotoFile = if (bulkOptions.importPhotos && item.incoming.photoStatus == RosterPhotoStatus.AVAILABLE) {
            item.incoming.photoFile
          } else {
            null
          }
          val wantsPhotoReplace = existingHasPhoto &&
            incomingPhotoFile != null &&
            item.fieldChoices[RosterConflictField.PHOTO] == FieldChoice.USE_IMPORTED
          val wantsPhotoAdd = !existingHasPhoto && incomingPhotoFile != null
          val photoToImport = if (wantsPhotoAdd || wantsPhotoReplace) incomingPhotoFile else null

          // Idempotency guard: skip if nothing actually changed.
          if (merged == latestExisting && photoToImport == null) {
            continue
          }

          operations += RosterCommitOperation(
            rowKey = item.incoming.rowKey,
            existingProfileId = latestExisting.id,
            profile = merged,
            photoFileToImport = photoToImport,
            replaceExistingPhoto = wantsPhotoReplace,
            isNew = false,
          )
        }
      }
    }
    return operations
  }

  fun mergeIntoExistingProfile(
    existing: PersonProfile,
    incoming: ParsedRosterContact,
    fieldChoices: Map<RosterConflictField, FieldChoice>,
    bulkOptions: RosterBulkOptions,
    allProfiles: List<PersonProfile>,
  ): PersonProfile {
    val base = existing.migrateLegacyTrainingFieldsToOtherDetails()

    fun resolveField(
      field: RosterConflictField,
      existingVal: String,
      incomingVal: String,
    ): String {
      val e = existingVal.trim()
      val i = incomingVal.trim()
      if (i.isEmpty()) return e
      if (e.isEmpty()) return if (bulkOptions.fillMissingInfo) i else e
      if (e.equals(i, ignoreCase = true)) return e
      return when (fieldChoices[field]) {
        FieldChoice.USE_IMPORTED -> i
        FieldChoice.KEEP_EXISTING, null -> if (bulkOptions.preserveExistingFields) e else i
      }
    }

    val resolvedName = resolveField(RosterConflictField.NAME, base.name, incoming.name)
    val resolvedService = resolveField(RosterConflictField.SERVICE, base.service, incoming.service)
    val resolvedBatch = resolveField(RosterConflictField.SERVICE_BATCH, base.serviceBatch, incoming.serviceBatch)
    val resolvedCadre = resolveField(RosterConflictField.CADRE, base.cadre, incoming.cadre)
    val resolvedDesignation = resolveField(RosterConflictField.DESIGNATION, base.designation, incoming.designation)
    val resolvedOrg = resolveField(RosterConflictField.ORGANISATION, base.organisation, incoming.organisation)

    val resolvedCategoryLabel = resolveField(
      RosterConflictField.CATEGORY,
      base.categoryLabel().orEmpty(),
      incoming.category,
    )
    val resolvedBuiltInCategory = resolvedCategoryLabel.takeIf { it.isNotEmpty() }?.let { PersonCategory.fromLabel(it) }
    val resolvedCustomCategory = when {
      resolvedCategoryLabel.isEmpty() -> null
      resolvedBuiltInCategory != null -> null
      else -> resolvedCategoryLabel
    }

    // Merge phones: preserve existing phones, labels, and primary preference; append unique new numbers as secondary
    val existingPhones = base.resolvedPhones()
    val phonesToAppend = if (bulkOptions.fillMissingInfo) {
      incoming.phones
        .filter { inc -> existingPhones.none { phonesMatch(it.value, inc) } }
        .fold(mutableListOf<String>()) { acc, p ->
          if (acc.none { phonesMatch(it, p) }) acc += p
          acc
        }
        .map { LabeledContactValue(value = it, label = LabeledContactValue.DEFAULT_LABEL, isPrimary = false) }
    } else {
      emptyList()
    }
    val mergedPhones = PersonProfile.normalizeContactList(
      raw = existingPhones + phonesToAppend,
      normalizer = DuplicateMatcher::normalizePhone,
    )

    // Merge emails: preserve existing emails, labels, primary; append unique new emails as secondary
    val existingEmails = base.resolvedEmails()
    val existingEmailSet = existingEmails.map { DuplicateMatcher.normalizeEmail(it.value) }.toSet()
    val emailsToAppend = if (bulkOptions.fillMissingInfo) {
      incoming.emails
        .filter { DuplicateMatcher.normalizeEmail(it) !in existingEmailSet }
        .distinctBy(DuplicateMatcher::normalizeEmail)
        .map { LabeledContactValue(value = it, label = LabeledContactValue.DEFAULT_LABEL, isPrimary = false) }
    } else {
      emptyList()
    }
    val mergedEmails = PersonProfile.normalizeContactList(
      raw = existingEmails + emailsToAppend,
      normalizer = DuplicateMatcher::normalizeEmail,
    )

    // Merge tags without duplicates
    val mergedTags = if (bulkOptions.fillMissingInfo && incoming.tags.isNotEmpty()) {
      DirectorySearch.normalizeTags(base.tags + incoming.tags, allProfiles)
    } else {
      base.tags
    }

    // Merge FC batch / training group / other details / UPSC rank lines without duplicating or overwriting notes
    val mergedOtherDetails = mergeOtherDetails(
      existingOtherDetails = base.otherDetails,
      fcBatch = incoming.fcBatch,
      trainingGroup = incoming.trainingGroup,
      incomingOtherDetails = incoming.otherDetails,
      rankChoice = fieldChoices[RosterConflictField.UPSC_RANK] ?: FieldChoice.KEEP_EXISTING,
      fillMissingInfo = bulkOptions.fillMissingInfo,
    )

    return base.copy(
      name = resolvedName,
      phone = mergedPhones.firstOrNull { it.isPrimary }?.value ?: base.phone,
      phones = mergedPhones,
      email = mergedEmails.firstOrNull { it.isPrimary }?.value ?: base.email,
      emails = mergedEmails,
      service = resolvedService,
      serviceBatch = resolvedBatch,
      cadre = resolvedCadre,
      designation = resolvedDesignation,
      organisation = resolvedOrg,
      category = resolvedBuiltInCategory,
      customCategory = resolvedCustomCategory,
      tags = mergedTags,
      otherDetails = mergedOtherDetails,
      // Explicitly preserve all personal fields, relationships, postings, photoFileName, id, createdAtEpochMs
      whereWeMet = base.whereWeMet,
      postings = base.postings,
      introductions = base.introductions,
      isFavourite = base.isFavourite,
      photoFileName = base.photoFileName,
      createdAtEpochMs = base.createdAtEpochMs,
    )
  }

  fun buildNewProfile(
    incoming: ParsedRosterContact,
    existingProfiles: List<PersonProfile>,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): PersonProfile {
    val distinctPhones = incoming.phones.fold(mutableListOf<String>()) { acc, p ->
      if (acc.none { phonesMatch(it, p) }) acc += p
      acc
    }
    val labeledPhones = distinctPhones.mapIndexed { idx, value ->
      LabeledContactValue(value = value, label = LabeledContactValue.DEFAULT_LABEL, isPrimary = idx == 0)
    }
    val labeledEmails = incoming.emails
      .distinctBy(DuplicateMatcher::normalizeEmail)
      .mapIndexed { idx, value ->
        LabeledContactValue(value = value, label = LabeledContactValue.DEFAULT_LABEL, isPrimary = idx == 0)
      }

    val builtInCat = incoming.category.takeIf { it.isNotBlank() }?.let { PersonCategory.fromLabel(it) }
    val customCat = if (builtInCat == null) incoming.category.takeIf { it.isNotBlank() } else null
    val normalizedTags = DirectorySearch.normalizeTags(incoming.tags, existingProfiles)

    val otherDetailsLines = computeMissingOtherDetailsLines(
      existingOtherDetails = "",
      fcBatch = incoming.fcBatch,
      trainingGroup = incoming.trainingGroup,
      incomingOtherDetails = incoming.otherDetails,
    )

    return PersonProfile(
      id = UUID.randomUUID().toString(),
      name = incoming.name.trim(),
      phone = labeledPhones.firstOrNull { it.isPrimary }?.value.orEmpty(),
      phones = labeledPhones,
      email = labeledEmails.firstOrNull { it.isPrimary }?.value.orEmpty(),
      emails = labeledEmails,
      service = incoming.service.trim(),
      serviceBatch = incoming.serviceBatch.trim(),
      cadre = incoming.cadre.trim(),
      designation = incoming.designation.trim(),
      organisation = incoming.organisation.trim(),
      category = builtInCat,
      customCategory = customCat,
      tags = normalizedTags,
      otherDetails = otherDetailsLines.joinToString("\n"),
      createdAtEpochMs = nowEpochMs,
      updatedAtEpochMs = nowEpochMs,
    )
  }

  fun applyBulkConflictAction(
    items: List<RosterPreviewItem>,
    keepExisting: Boolean,
    skipUnresolved: Boolean,
  ): List<RosterPreviewItem> {
    return items.map { item ->
      when (item.classification) {
        RosterContactClassification.CONFLICT -> {
          if (skipUnresolved) {
            item.copy(selected = false, action = RosterItemAction.SKIP)
          } else if (keepExisting && item.matchedProfile != null && item.duplicateWithinRosterOfIndex == null) {
            val choices = item.differences.associate { it.field to FieldChoice.KEEP_EXISTING } +
              if (item.hasPhotoConflict) mapOf(RosterConflictField.PHOTO to FieldChoice.KEEP_EXISTING) else emptyMap()
            val hasMissingToImport = item.newPhonesToAdd.isNotEmpty() ||
              item.newEmailsToAdd.isNotEmpty() ||
              item.newTagsToAdd.isNotEmpty() ||
              item.otherDetailsLinesToAdd.isNotEmpty() ||
              item.willAddPhoto
            item.copy(
              fieldChoices = choices,
              rankStatus = if (item.rankStatus == RosterRankStatus.CONFLICT) RosterRankStatus.PRESERVED else item.rankStatus,
              action = if (hasMissingToImport) RosterItemAction.MERGE else RosterItemAction.SKIP,
              selected = hasMissingToImport,
            )
          } else {
            item
          }
        }
        RosterContactClassification.AMBIGUOUS -> {
          if (skipUnresolved) item.copy(selected = false, action = RosterItemAction.SKIP) else item
        }
        else -> item
      }
    }
  }

  internal fun applyBulkDefaultsToIncoming(
    incoming: ParsedRosterContact,
    bulkOptions: RosterBulkOptions,
  ): ParsedRosterContact {
    val combinedTags = (incoming.tags + bulkOptions.tags)
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinctBy { it.lowercase(Locale.ROOT) }
    return incoming.copy(
      category = incoming.category.ifBlank { bulkOptions.category.trim() },
      tags = combinedTags,
      serviceBatch = incoming.serviceBatch.ifBlank { bulkOptions.serviceBatch.trim() },
      fcBatch = incoming.fcBatch.ifBlank { bulkOptions.fcBatch.trim() },
    )
  }

  internal data class RankConflict(
    val existing: UpscRankLine,
    val incoming: UpscRankLine,
  )

  internal data class OtherDetailsMergePlan(
    val linesToAppend: List<String>,
    val rankConflicts: List<RankConflict>,
  )

  private val UPSC_RANK_REGEX = Regex("^UPSC\\s+(\\d{4})\\s+Rank\\s+(\\d+)$", RegexOption.IGNORE_CASE)

  internal fun parseUpscRankLine(rawLine: String): UpscRankLine? {
    val trimmed = rawLine.trim()
    val match = UPSC_RANK_REGEX.matchEntire(trimmed) ?: return null
    val year = match.groupValues[1].toIntOrNull() ?: return null
    val rank = match.groupValues[2].toIntOrNull() ?: return null
    return UpscRankLine(year = year, rank = rank, rawLine = trimmed)
  }

  internal fun extractUpscRankLines(text: String): List<UpscRankLine> =
    splitOtherDetailsLines(text).mapNotNull { parseUpscRankLine(it) }

  internal fun splitOtherDetailsLines(text: String): List<String> =
    text.replace("\r\n", "\n")
      .replace('\r', '\n')
      .split('\n')
      .map { it.trim() }
      .filter { it.isNotEmpty() }

  internal fun normalizeOtherDetailsLine(line: String): String =
    line.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

  internal fun analyzeOtherDetailsMerge(
    existingOtherDetails: String,
    fcBatch: String,
    trainingGroup: String,
    incomingOtherDetails: String,
  ): OtherDetailsMergePlan {
    val existingLines = splitOtherDetailsLines(existingOtherDetails)
    val existingNormalized = existingLines.map(::normalizeOtherDetailsLine).toSet()
    val existingRanksByYear = linkedMapOf<Int, UpscRankLine>()
    for (line in existingLines) {
      val parsed = parseUpscRankLine(line)
      if (parsed != null && parsed.year !in existingRanksByYear) {
        existingRanksByYear[parsed.year] = parsed
      }
    }

    val linesToAppend = mutableListOf<String>()
    val queuedNormalized = hashSetOf<String>()
    val queuedRanksByYear = linkedMapOf<Int, UpscRankLine>()
    val rankConflicts = mutableListOf<RankConflict>()

    val fc = fcBatch.trim()
    if (fc.isNotEmpty()) {
      val standardLine = "Foundation Course batch: $fc"
      val standardNorm = normalizeOtherDetailsLine(standardLine)
      val altNorm = normalizeOtherDetailsLine("Foundation Course: $fc")
      if (standardNorm !in existingNormalized && altNorm !in existingNormalized && queuedNormalized.add(standardNorm)) {
        linesToAppend += standardLine
      }
    }

    val tg = trainingGroup.trim()
    if (tg.isNotEmpty()) {
      val tgLine = "Training group: $tg"
      val tgNorm = normalizeOtherDetailsLine(tgLine)
      if (tgNorm !in existingNormalized && queuedNormalized.add(tgNorm)) {
        linesToAppend += tgLine
      }
    }

    for (part in splitOtherDetailsLines(incomingOtherDetails)) {
      val incomingRank = parseUpscRankLine(part)
      if (incomingRank != null) {
        val existingRank = existingRanksByYear[incomingRank.year]
        if (existingRank != null) {
          if (existingRank.rank != incomingRank.rank) {
            if (rankConflicts.none { it.existing.year == incomingRank.year }) {
              rankConflicts += RankConflict(existing = existingRank, incoming = incomingRank)
            }
          }
          // Identical rank for the same year -> skip
        } else if (incomingRank.year !in queuedRanksByYear) {
          queuedRanksByYear[incomingRank.year] = incomingRank
          queuedNormalized.add(normalizeOtherDetailsLine(incomingRank.rawLine))
          linesToAppend += incomingRank.rawLine
        }
      } else {
        val partNorm = normalizeOtherDetailsLine(part)
        if (partNorm !in existingNormalized && queuedNormalized.add(partNorm)) {
          linesToAppend += part
        }
      }
    }

    return OtherDetailsMergePlan(
      linesToAppend = linesToAppend,
      rankConflicts = rankConflicts,
    )
  }

  internal fun mergeOtherDetails(
    existingOtherDetails: String,
    fcBatch: String,
    trainingGroup: String,
    incomingOtherDetails: String,
    rankChoice: FieldChoice,
    fillMissingInfo: Boolean,
  ): String {
    val plan = analyzeOtherDetailsMerge(
      existingOtherDetails = existingOtherDetails,
      fcBatch = fcBatch,
      trainingGroup = trainingGroup,
      incomingOtherDetails = incomingOtherDetails,
    )

    val replaceByYear = if (rankChoice == FieldChoice.USE_IMPORTED) {
      plan.rankConflicts.associate { it.existing.year to it.incoming.rawLine }
    } else {
      emptyMap()
    }
    val toAppend = if (fillMissingInfo) plan.linesToAppend else emptyList()

    if (replaceByYear.isEmpty() && toAppend.isEmpty()) {
      return existingOtherDetails
    }

    val existingRawLines = existingOtherDetails
      .replace("\r\n", "\n")
      .replace('\r', '\n')
      .split('\n')
      .let { raw -> if (raw.size == 1 && raw[0].isEmpty()) emptyList() else raw }

    val updatedExistingLines = existingRawLines.map { line ->
      val parsed = parseUpscRankLine(line)
      if (parsed != null && parsed.year in replaceByYear) {
        replaceByYear.getValue(parsed.year)
      } else {
        line
      }
    }

    return (updatedExistingLines + toAppend).joinToString("\n")
  }

  internal fun computeMissingOtherDetailsLines(
    existingOtherDetails: String,
    fcBatch: String,
    trainingGroup: String,
    incomingOtherDetails: String,
  ): List<String> = analyzeOtherDetailsMerge(
    existingOtherDetails = existingOtherDetails,
    fcBatch = fcBatch,
    trainingGroup = trainingGroup,
    incomingOtherDetails = incomingOtherDetails,
  ).linesToAppend

  private fun effectiveIncomingForNew(
    incoming: ParsedRosterContact,
    bulkOptions: RosterBulkOptions,
  ): ParsedRosterContact = applyBulkDefaultsToIncoming(incoming, bulkOptions)

  private fun normalizeNameServiceKey(name: String, service: String): String? {
    val n = name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    val s = service.trim().lowercase(Locale.ROOT)
    if (n.isEmpty() || s.isEmpty()) return null
    return "$n|$s"
  }
}
