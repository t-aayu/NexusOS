package com.nexus.prm.data.conflict

import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.roster.RosterImportEngine
import java.util.Locale

enum class ConflictSourceMode(
  val existingLabel: String,
  val incomingLabel: String,
  val existingPhotoLabel: String,
  val incomingPhotoLabel: String,
) {
  IMPORT_TO_NEXUS(
    existingLabel = "Existing NexusOS contact",
    incomingLabel = "Incoming contact",
    existingPhotoLabel = "NexusOS photograph",
    incomingPhotoLabel = "Imported photograph",
  ),
  EXPORT_TO_ANDROID(
    existingLabel = "Existing Android contact",
    incomingLabel = "NexusOS contact",
    existingPhotoLabel = "Android Contacts photograph",
    incomingPhotoLabel = "NexusOS photograph",
  ),
  BACKUP_MERGE_RESTORE(
    existingLabel = "Current NexusOS contact",
    incomingLabel = "Backup contact",
    existingPhotoLabel = "NexusOS photograph",
    incomingPhotoLabel = "Backup photograph",
  ),
}

enum class ConflictScalarField(val label: String) {
  NAME("Name"),
  SERVICE("Service"),
  SERVICE_BATCH("Service batch"),
  CADRE("Cadre"),
  DESIGNATION("Designation"),
  ORGANISATION("Organisation"),
  CATEGORY("Category"),
  UPSC_RANK("UPSC rank"),
  OTHER_DETAILS("Other Details"),
  PERSONAL_NOTES("Personal notes"),
}

enum class ScalarChoice {
  KEEP_EXISTING,
  USE_INCOMING,
  USE_FORMATTED_EXPORT,
  COMBINE,
  CUSTOM,
}

enum class CollectionChoice(val label: String) {
  KEEP_EXISTING("Keep existing"),
  USE_INCOMING("Use incoming"),
  COMBINE("Combine"),
}

enum class PhotoChoice(val label: String) {
  KEEP_EXISTING("Keep existing"),
  USE_INCOMING("Use incoming"),
  NO_PHOTO("No photo"),
}

enum class BulkConflictRule(val label: String) {
  KEEP_EXISTING_ALL("Keep existing values for all conflicts"),
  ADD_MISSING_ONLY("Add missing information only"),
  COMBINE_PHONES_AND_EMAILS("Combine all unique phones & emails"),
  PRESERVE_EXISTING_PHOTOS("Preserve all existing photographs"),
  PREFER_INCOMING_PHOTOS("Prefer incoming photographs"),
  USE_INCOMING_NAMES("Use incoming names"),
  KEEP_EXISTING_NAMES("Preserve existing names"),
  SKIP_UNRESOLVED("Skip unresolved conflicts"),
}

data class SelectableContactValue(
  val key: String,
  val value: String,
  val label: String,
  val isPrimary: Boolean,
  val fromExisting: Boolean,
  val fromIncoming: Boolean,
  val selected: Boolean,
  val belongsToOtherProfile: Boolean = false,
)

data class ConflictContactSnapshot(
  val name: String = "",
  val formattedExportName: String? = null,
  val phones: List<LabeledContactValue> = emptyList(),
  val emails: List<LabeledContactValue> = emptyList(),
  val hasPhoto: Boolean = false,
  val photoBytes: ByteArray? = null,
  val photoFileName: String? = null,
  val service: String = "",
  val serviceBatch: String = "",
  val cadre: String = "",
  val designation: String = "",
  val organisation: String = "",
  val category: String = "",
  val tags: List<String> = emptyList(),
  val groups: List<String> = emptyList(),
  val otherDetails: String = "",
  val upscRankLine: String = "",
  val personalNotes: String = "",
) {
  fun scalarValue(field: ConflictScalarField): String = when (field) {
    ConflictScalarField.NAME -> name.trim()
    ConflictScalarField.SERVICE -> service.trim()
    ConflictScalarField.SERVICE_BATCH -> serviceBatch.trim()
    ConflictScalarField.CADRE -> cadre.trim()
    ConflictScalarField.DESIGNATION -> designation.trim()
    ConflictScalarField.ORGANISATION -> organisation.trim()
    ConflictScalarField.CATEGORY -> category.trim()
    ConflictScalarField.UPSC_RANK -> upscRankLine.trim()
    ConflictScalarField.OTHER_DETAILS -> otherDetails.trim()
    ConflictScalarField.PERSONAL_NOTES -> personalNotes.trim()
  }

  companion object {
    fun fromProfile(
      profile: PersonProfile,
      formattedExportName: String? = null,
      groupNames: List<String> = emptyList(),
      photoBytes: ByteArray? = null,
    ): ConflictContactSnapshot {
      val rankLine = profile.otherDetails.lines()
        .map { it.trim() }
        .firstOrNull { RosterImportEngine.parseUpscRankLine(it) != null }
        .orEmpty()
      val currentPosting = profile.currentPosting()
      return ConflictContactSnapshot(
        name = profile.name,
        formattedExportName = formattedExportName,
        phones = profile.resolvedPhones(),
        emails = profile.resolvedEmails(),
        hasPhoto = !profile.photoFileName.isNullOrBlank() || photoBytes != null,
        photoBytes = photoBytes,
        photoFileName = profile.photoFileName,
        service = profile.service,
        serviceBatch = profile.serviceBatch,
        cadre = profile.cadre,
        designation = currentPosting?.designation?.takeIf { it.isNotBlank() } ?: profile.designation,
        organisation = currentPosting?.organisation?.takeIf { it.isNotBlank() } ?: profile.organisation,
        category = profile.categoryLabel().orEmpty(),
        tags = profile.tags,
        groups = groupNames,
        otherDetails = profile.otherDetails,
        upscRankLine = rankLine,
        personalNotes = profile.whereWeMet,
      )
    }
  }
}

data class FieldConflictDraft(
  val itemId: String,
  val mode: ConflictSourceMode,
  val isAmbiguousIdentity: Boolean = false,
  val existing: ConflictContactSnapshot,
  val incoming: ConflictContactSnapshot,
  val supportedFields: Set<ConflictScalarField> = ConflictScalarField.entries.toSet(),
  val scalarChoices: Map<ConflictScalarField, ScalarChoice>,
  val customName: String = "",
  val phones: List<SelectableContactValue>,
  val emails: List<SelectableContactValue>,
  val photoChoice: PhotoChoice,
  val tagsChoice: CollectionChoice = CollectionChoice.COMBINE,
  val groupsChoice: CollectionChoice = CollectionChoice.COMBINE,
  val skipped: Boolean = false,
) {
  fun differingScalarFields(): List<ConflictScalarField> = supportedFields.filter { field ->
    val ex = existing.scalarValue(field)
    val inc = if (field == ConflictScalarField.NAME && mode == ConflictSourceMode.EXPORT_TO_ANDROID) {
      incoming.formattedExportName?.takeIf { it.isNotBlank() } ?: incoming.name.trim()
    } else {
      incoming.scalarValue(field)
    }
    ex.isNotEmpty() && inc.isNotEmpty() && !ex.equals(inc, ignoreCase = true)
  }

  fun hasAnyDifference(field: ConflictScalarField): Boolean {
    val ex = existing.scalarValue(field)
    val inc = incoming.scalarValue(field)
    return !ex.equals(inc, ignoreCase = true)
  }

  fun resolvedScalar(field: ConflictScalarField): String {
    val ex = existing.scalarValue(field)
    val inc = incoming.scalarValue(field)
    val choice = scalarChoices[field] ?: defaultScalarChoice(ex, inc)
    return when (choice) {
      ScalarChoice.KEEP_EXISTING -> ex.ifEmpty { inc }
      ScalarChoice.USE_INCOMING -> inc.ifEmpty { ex }
      ScalarChoice.USE_FORMATTED_EXPORT ->
        incoming.formattedExportName?.takeIf { it.isNotBlank() } ?: inc.ifEmpty { ex }
      ScalarChoice.CUSTOM -> if (field == ConflictScalarField.NAME) {
        customName.trim().ifEmpty { ex.ifEmpty { inc } }
      } else {
        ex.ifEmpty { inc }
      }
      ScalarChoice.COMBINE -> combineTextBlocks(ex, inc)
    }
  }

  fun resolvedPhones(): List<LabeledContactValue> {
    val chosen = phones.filter { it.selected }
    if (chosen.isEmpty()) return emptyList()
    val hasPrimary = chosen.any { it.isPrimary }
    return chosen.mapIndexed { idx, p ->
      LabeledContactValue(
        value = p.value,
        label = p.label.trim().ifEmpty { LabeledContactValue.DEFAULT_LABEL },
        isPrimary = if (hasPrimary) p.isPrimary else idx == 0,
      )
    }
  }

  fun resolvedEmails(): List<LabeledContactValue> {
    val chosen = emails.filter { it.selected }
    if (chosen.isEmpty()) return emptyList()
    val hasPrimary = chosen.any { it.isPrimary }
    return chosen.mapIndexed { idx, e ->
      LabeledContactValue(
        value = e.value,
        label = e.label.trim().ifEmpty { LabeledContactValue.DEFAULT_LABEL },
        isPrimary = if (hasPrimary) e.isPrimary else idx == 0,
      )
    }
  }

  fun resolvedTags(): List<String> = when (tagsChoice) {
    CollectionChoice.KEEP_EXISTING -> existing.tags
    CollectionChoice.USE_INCOMING -> incoming.tags
    CollectionChoice.COMBINE -> (existing.tags + incoming.tags)
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinctBy { it.lowercase(Locale.ROOT) }
  }

  fun resolvedGroups(): List<String> = when (groupsChoice) {
    CollectionChoice.KEEP_EXISTING -> existing.groups
    CollectionChoice.USE_INCOMING -> incoming.groups
    CollectionChoice.COMBINE -> (existing.groups + incoming.groups)
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .distinctBy { it.lowercase(Locale.ROOT) }
  }

  fun wouldRemoveExistingPhoneOrEmail(): Boolean =
    phones.any { it.fromExisting && !it.selected } || emails.any { it.fromExisting && !it.selected }

  fun mergedPreview(): ConflictContactSnapshot = ConflictContactSnapshot(
    name = resolvedScalar(ConflictScalarField.NAME),
    phones = resolvedPhones(),
    emails = resolvedEmails(),
    hasPhoto = when (photoChoice) {
      PhotoChoice.KEEP_EXISTING -> existing.hasPhoto
      PhotoChoice.USE_INCOMING -> incoming.hasPhoto
      PhotoChoice.NO_PHOTO -> false
    },
    photoBytes = when (photoChoice) {
      PhotoChoice.KEEP_EXISTING -> existing.photoBytes
      PhotoChoice.USE_INCOMING -> incoming.photoBytes
      PhotoChoice.NO_PHOTO -> null
    },
    photoFileName = when (photoChoice) {
      PhotoChoice.KEEP_EXISTING -> existing.photoFileName
      PhotoChoice.USE_INCOMING -> incoming.photoFileName
      PhotoChoice.NO_PHOTO -> null
    },
    service = resolvedScalar(ConflictScalarField.SERVICE),
    serviceBatch = resolvedScalar(ConflictScalarField.SERVICE_BATCH),
    cadre = resolvedScalar(ConflictScalarField.CADRE),
    designation = resolvedScalar(ConflictScalarField.DESIGNATION),
    organisation = resolvedScalar(ConflictScalarField.ORGANISATION),
    category = resolvedScalar(ConflictScalarField.CATEGORY),
    tags = resolvedTags(),
    groups = resolvedGroups(),
    otherDetails = resolvedScalar(ConflictScalarField.OTHER_DETAILS),
    upscRankLine = resolvedScalar(ConflictScalarField.UPSC_RANK),
    personalNotes = resolvedScalar(ConflictScalarField.PERSONAL_NOTES),
  )

  private fun defaultScalarChoice(ex: String, inc: String): ScalarChoice = when {
    ex.isEmpty() && inc.isNotEmpty() -> ScalarChoice.USE_INCOMING
    else -> ScalarChoice.KEEP_EXISTING
  }
}

object ContactConflictResolutionEngine {
  /**
   * Creates a safe, non-destructive default conflict draft:
   * - Preserves existing populated fields, primary phone, photo, and notes.
   * - Fills missing fields from incoming.
   * - Combines unique phones, emails, tags, and groups without duplicates.
   */
  fun createSafeDefaultDraft(
    itemId: String,
    mode: ConflictSourceMode,
    existing: ConflictContactSnapshot,
    incoming: ConflictContactSnapshot,
    supportedFields: Set<ConflictScalarField> = ConflictScalarField.entries.toSet(),
    isAmbiguousIdentity: Boolean = false,
    otherProfilePhoneKeys: Set<String> = emptySet(),
  ): FieldConflictDraft {
    val scalarChoices = buildMap {
      for (field in supportedFields) {
        val ex = existing.scalarValue(field)
        val inc = incoming.scalarValue(field)
        put(
          field,
          when {
            ex.isEmpty() && inc.isNotEmpty() -> ScalarChoice.USE_INCOMING
            field == ConflictScalarField.OTHER_DETAILS && ex.isNotEmpty() && inc.isNotEmpty() && !ex.equals(inc, ignoreCase = true) ->
              ScalarChoice.COMBINE
            else -> ScalarChoice.KEEP_EXISTING
          },
        )
      }
    }

    val mergedPhones = mergePhoneEntries(existing.phones, incoming.phones, otherProfilePhoneKeys)
    val mergedEmails = mergeEmailEntries(existing.emails, incoming.emails)

    val defaultPhoto = when {
      existing.hasPhoto -> PhotoChoice.KEEP_EXISTING
      incoming.hasPhoto -> PhotoChoice.USE_INCOMING
      else -> PhotoChoice.KEEP_EXISTING
    }

    return FieldConflictDraft(
      itemId = itemId,
      mode = mode,
      isAmbiguousIdentity = isAmbiguousIdentity,
      existing = existing,
      incoming = incoming,
      supportedFields = supportedFields,
      scalarChoices = scalarChoices,
      customName = existing.name.ifBlank { incoming.name },
      phones = mergedPhones,
      emails = mergedEmails,
      photoChoice = defaultPhoto,
      tagsChoice = CollectionChoice.COMBINE,
      groupsChoice = CollectionChoice.COMBINE,
      skipped = isAmbiguousIdentity,
    )
  }

  /**
   * Applies a bulk conflict rule across a list of drafts.
   * Ambiguous identity drafts are NEVER resolved automatically by bulk rules.
   */
  fun applyBulkRule(
    drafts: List<FieldConflictDraft>,
    rule: BulkConflictRule,
  ): List<FieldConflictDraft> = drafts.map { draft ->
    if (draft.isAmbiguousIdentity) {
      // Never auto-resolve ambiguous identities
      return@map if (rule == BulkConflictRule.SKIP_UNRESOLVED) draft.copy(skipped = true) else draft
    }
    when (rule) {
      BulkConflictRule.KEEP_EXISTING_ALL -> draft.copy(
        scalarChoices = draft.supportedFields.associateWith { f ->
          if (draft.existing.scalarValue(f).isNotEmpty()) ScalarChoice.KEEP_EXISTING else ScalarChoice.USE_INCOMING
        },
        photoChoice = if (draft.existing.hasPhoto) PhotoChoice.KEEP_EXISTING else if (draft.incoming.hasPhoto) PhotoChoice.USE_INCOMING else PhotoChoice.KEEP_EXISTING,
        skipped = false,
      )
      BulkConflictRule.ADD_MISSING_ONLY -> draft.copy(
        scalarChoices = draft.supportedFields.associateWith { f ->
          if (draft.existing.scalarValue(f).isEmpty() && draft.incoming.scalarValue(f).isNotEmpty()) {
            ScalarChoice.USE_INCOMING
          } else {
            ScalarChoice.KEEP_EXISTING
          }
        },
        phones = draft.phones.map { it.copy(selected = true) },
        emails = draft.emails.map { it.copy(selected = true) },
        photoChoice = if (draft.existing.hasPhoto) PhotoChoice.KEEP_EXISTING else if (draft.incoming.hasPhoto) PhotoChoice.USE_INCOMING else PhotoChoice.KEEP_EXISTING,
        tagsChoice = CollectionChoice.COMBINE,
        groupsChoice = CollectionChoice.COMBINE,
        skipped = false,
      )
      BulkConflictRule.COMBINE_PHONES_AND_EMAILS -> draft.copy(
        phones = draft.phones.map { it.copy(selected = true) },
        emails = draft.emails.map { it.copy(selected = true) },
        skipped = false,
      )
      BulkConflictRule.PRESERVE_EXISTING_PHOTOS -> draft.copy(
        photoChoice = if (draft.existing.hasPhoto) PhotoChoice.KEEP_EXISTING else if (draft.incoming.hasPhoto) PhotoChoice.USE_INCOMING else PhotoChoice.KEEP_EXISTING,
      )
      BulkConflictRule.PREFER_INCOMING_PHOTOS -> draft.copy(
        photoChoice = if (draft.incoming.hasPhoto) PhotoChoice.USE_INCOMING else PhotoChoice.KEEP_EXISTING,
      )
      BulkConflictRule.USE_INCOMING_NAMES -> draft.copy(
        scalarChoices = draft.scalarChoices + (
          ConflictScalarField.NAME to if (draft.mode == ConflictSourceMode.EXPORT_TO_ANDROID && !draft.incoming.formattedExportName.isNullOrBlank()) {
            ScalarChoice.USE_FORMATTED_EXPORT
          } else {
            ScalarChoice.USE_INCOMING
          }
          ),
        skipped = false,
      )
      BulkConflictRule.KEEP_EXISTING_NAMES -> draft.copy(
        scalarChoices = draft.scalarChoices + (ConflictScalarField.NAME to ScalarChoice.KEEP_EXISTING),
      )
      BulkConflictRule.SKIP_UNRESOLVED -> if (draft.differingScalarFields().isNotEmpty()) {
        draft.copy(skipped = true)
      } else {
        draft
      }
    }
  }

  private fun mergePhoneEntries(
    existing: List<LabeledContactValue>,
    incoming: List<LabeledContactValue>,
    otherProfilePhoneKeys: Set<String>,
  ): List<SelectableContactValue> {
    val entries = mutableListOf<SelectableContactValue>()
    for (p in existing) {
      val key = RosterImportEngine.canonicalPhoneVariants(p.value).minByOrNull { it.length } ?: p.value.trim()
      if (key.isBlank()) continue
      if (entries.none { RosterImportEngine.phonesMatch(it.value, p.value) }) {
        entries += SelectableContactValue(
          key = key,
          value = p.value.trim(),
          label = p.label.trim().ifEmpty { LabeledContactValue.DEFAULT_LABEL },
          isPrimary = p.isPrimary,
          fromExisting = true,
          fromIncoming = false,
          selected = true,
          belongsToOtherProfile = key in otherProfilePhoneKeys,
        )
      }
    }
    for (p in incoming) {
      val key = RosterImportEngine.canonicalPhoneVariants(p.value).minByOrNull { it.length } ?: p.value.trim()
      if (key.isBlank()) continue
      val matchIdx = entries.indexOfFirst { RosterImportEngine.phonesMatch(it.value, p.value) }
      if (matchIdx >= 0) {
        entries[matchIdx] = entries[matchIdx].copy(fromIncoming = true)
      } else {
        entries += SelectableContactValue(
          key = key,
          value = p.value.trim(),
          label = p.label.trim().ifEmpty { LabeledContactValue.DEFAULT_LABEL },
          isPrimary = entries.isEmpty() && p.isPrimary,
          fromExisting = false,
          fromIncoming = true,
          selected = true,
          belongsToOtherProfile = key in otherProfilePhoneKeys,
        )
      }
    }
    if (entries.isNotEmpty() && entries.none { it.isPrimary }) {
      entries[0] = entries[0].copy(isPrimary = true)
    }
    return entries
  }

  private fun mergeEmailEntries(
    existing: List<LabeledContactValue>,
    incoming: List<LabeledContactValue>,
  ): List<SelectableContactValue> {
    val entries = mutableListOf<SelectableContactValue>()
    for (e in existing) {
      val norm = DuplicateMatcher.normalizeEmail(e.value)
      if (norm.isEmpty()) continue
      if (entries.none { it.key == norm }) {
        entries += SelectableContactValue(
          key = norm,
          value = e.value.trim(),
          label = e.label.trim().ifEmpty { LabeledContactValue.DEFAULT_LABEL },
          isPrimary = e.isPrimary,
          fromExisting = true,
          fromIncoming = false,
          selected = true,
        )
      }
    }
    for (e in incoming) {
      val norm = DuplicateMatcher.normalizeEmail(e.value)
      if (norm.isEmpty()) continue
      val matchIdx = entries.indexOfFirst { it.key == norm }
      if (matchIdx >= 0) {
        entries[matchIdx] = entries[matchIdx].copy(fromIncoming = true)
      } else {
        entries += SelectableContactValue(
          key = norm,
          value = e.value.trim(),
          label = e.label.trim().ifEmpty { LabeledContactValue.DEFAULT_LABEL },
          isPrimary = entries.isEmpty() && e.isPrimary,
          fromExisting = false,
          fromIncoming = true,
          selected = true,
        )
      }
    }
    if (entries.isNotEmpty() && entries.none { it.isPrimary }) {
      entries[0] = entries[0].copy(isPrimary = true)
    }
    return entries
  }
}

private fun combineTextBlocks(existing: String, incoming: String): String {
  if (existing.isBlank()) return incoming.trim()
  if (incoming.isBlank()) return existing.trim()
  val existingNormLines = existing.lines()
    .map { it.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT) }
    .filter { it.isNotEmpty() }
    .toSet()
  val missingLines = incoming.lines()
    .map { it.trim() }
    .filter { line ->
      val norm = line.replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
      norm.isNotEmpty() && norm !in existingNormLines
    }
  return if (missingLines.isEmpty()) existing.trim() else "${existing.trim()}\n${missingLines.joinToString("\n")}"
}
