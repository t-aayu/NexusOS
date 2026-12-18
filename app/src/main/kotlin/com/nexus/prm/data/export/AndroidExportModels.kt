package com.nexus.prm.data.export

import com.nexus.prm.data.LabeledContactValue
import com.nexus.prm.data.PersonProfile
import kotlinx.serialization.Serializable

enum class ExportNamingPreset(
  val label: String,
  val template: String,
) {
  ORIGINAL_NAME("Original name", "{name}"),
  NAME_SERVICE("Name + Service", "{name} {service}"),
  NAME_SERVICE_BATCH("Name + Service + Batch", "{name} {service} {batch}"),
  NAME_SERVICE_CADRE("Name + Service + Cadre", "{name} {service} {cadre}"),
  NAME_SERVICE_BATCH_CADRE("Name + Service + Batch + Cadre", "{name} {service} {batch} {cadre}"),
  NAME_SERVICE_BATCH_BRACKETS("Name + (Service Batch)", "{name} ({service} {batch})"),
  NAME_SERVICE_BATCH_CADRE_BRACKETS("Name + (Service Batch Cadre)", "{name} ({service} {batch} {cadre})"),
  CUSTOM("Custom format", "{name} ({service} {batch})"),
}

data class ExportFieldSelection(
  val includePhones: Boolean = true,
  val includeEmails: Boolean = true,
  val includePhoto: Boolean = true,
  val includeService: Boolean = true,
  val includeServiceBatch: Boolean = true,
  val includeCadre: Boolean = true,
  val includeDesignation: Boolean = true,
  val includeOrganisation: Boolean = true,
  // Opt-in sensitive / optional fields — ALWAYS off by default and never persisted across sessions
  val includeFoundationCourse: Boolean = false,
  val includeOtherDetails: Boolean = false,
  val includeUpscRank: Boolean = false,
  val includeTags: Boolean = false,
  val includeCategory: Boolean = false,
  val includePersonalNotes: Boolean = false,
  val includeIntroducedBy: Boolean = false,
  val includePostingHistory: Boolean = false,
) {
  val hasSensitiveFieldsEnabled: Boolean
    get() = includeUpscRank ||
      includePersonalNotes ||
      includeIntroducedBy ||
      includeOtherDetails ||
      includePostingHistory ||
      includeTags
}

@Serializable
data class ExportAccountDestination(
  val accountName: String?,
  val accountType: String?,
  val displayLabel: String,
  val isSyncable: Boolean = false,
  val isLocal: Boolean = false,
) {
  val accountKey: String
    get() = "${accountType.orEmpty()}|${accountName.orEmpty()}"
}

data class AndroidGroupInfo(
  val groupId: Long,
  val title: String,
  val accountName: String?,
  val accountType: String?,
)

data class ExistingAndroidRawContact(
  val rawContactId: Long,
  val contactId: Long,
  val lookupKey: String? = null,
  val accountName: String? = null,
  val accountType: String? = null,
  val version: Int = 1,
  val isReadOnly: Boolean = false,
  val displayName: String = "",
  val phones: List<LabeledContactValue> = emptyList(),
  val emails: List<LabeledContactValue> = emptyList(),
  val organisation: String = "",
  val designation: String = "",
  val notes: String = "",
  val hasPhoto: Boolean = false,
  val photoBytes: ByteArray? = null,
  val groupIds: Set<Long> = emptySet(),
  val linkedRawContactCount: Int = 1,
) {
  val accountKey: String
    get() = "${accountType.orEmpty()}|${accountName.orEmpty()}"
}

enum class ExportClassification(val label: String) {
  NEW("New"),
  SAFE_UPDATE("Safe update"),
  ALREADY_SAVED("Already saved"),
  CONFLICT("Conflict"),
  AMBIGUOUS("Ambiguous"),
  READ_ONLY("Read-only"),
  INVALID("Invalid"),
}

enum class ExportConflictField(val label: String) {
  NAME("Contact name"),
  ORGANISATION("Organisation"),
  DESIGNATION("Designation"),
  NOTES("NexusOS notes section"),
  PHOTO("Photograph"),
}

enum class ExportFieldChoice {
  KEEP_EXISTING,
  USE_NEXUS,
}

enum class ExportItemAction {
  CREATE_NEW,
  UPDATE_EXISTING,
  CREATE_SEPARATE,
  SKIP,
}

data class ExportFieldDifference(
  val field: ExportConflictField,
  val existingValue: String,
  val incomingValue: String,
)

data class ExportPreviewItem(
  val profile: PersonProfile,
  val proposedDisplayName: String,
  val proposedNotesSection: String?,
  val classification: ExportClassification,
  val matchedRawContact: ExistingAndroidRawContact? = null,
  val candidateRawContacts: List<ExistingAndroidRawContact> = emptyList(),
  val matchReason: String = "",
  val differences: List<ExportFieldDifference> = emptyList(),
  val phonesToAdd: List<LabeledContactValue> = emptyList(),
  val emailsToAdd: List<LabeledContactValue> = emptyList(),
  val willAddPhoto: Boolean = false,
  val hasPhotoConflict: Boolean = false,
  val issueMessage: String? = null,
  val selectedPhones: Set<String> = profile.allPhoneValues().toSet(),
  val selectedEmails: Set<String> = profile.allEmailValues().toSet(),
  val selected: Boolean = false,
  val action: ExportItemAction = ExportItemAction.SKIP,
  val targetRawContactId: Long? = null,
  val fieldChoices: Map<ExportConflictField, ExportFieldChoice> = emptyMap(),
  val customDisplayName: String? = null,
  val separateExportConfirmed: Boolean = false,
  val fingerprint: String = "",
) {
  val isEligibleForExport: Boolean
    get() = classification != ExportClassification.INVALID &&
      classification != ExportClassification.READ_ONLY &&
      classification != ExportClassification.ALREADY_SAVED

  val hasUnresolvedConflict: Boolean
    get() = when (classification) {
      ExportClassification.AMBIGUOUS ->
        action == ExportItemAction.UPDATE_EXISTING && targetRawContactId == null
      ExportClassification.CONFLICT ->
        action == ExportItemAction.UPDATE_EXISTING && differences.any { it.field !in fieldChoices }
      else -> false
    }
}

enum class ContactAndroidSyncStatus(val label: String) {
  ONLY_IN_NEXUS("Available only in NexusOS"),
  SAVED_IN_ANDROID("Saved in Android Contacts"),
  PREVIOUSLY_EXPORTED("Previously exported"),
  UPDATES_AVAILABLE("Updates available"),
  MULTIPLE_MATCHES("Multiple possible matches"),
  NO_LONGER_FOUND("Contact no longer found"),
  UNAVAILABLE("Status unavailable"),
}

data class ContactAndroidStatusInfo(
  val status: ContactAndroidSyncStatus,
  val matchedContactId: Long? = null,
  val matchedLookupKey: String? = null,
  val matchedRawContactId: Long? = null,
)

@Serializable
enum class ExportRecordOutcome {
  CREATED,
  UPDATED,
  SKIPPED,
  FAILED,
}

@Serializable
data class ExportedContactRecord(
  val profileId: String,
  val rawContactId: Long?,
  val contactId: Long?,
  val lookupKey: String?,
  val accountName: String?,
  val accountType: String?,
  val outcome: ExportRecordOutcome,
  val fingerprint: String,
  val exportedNotesSection: String? = null,
  val postExportVersion: Int = 1,
  val exportedDisplayName: String = "",
  val failureReason: String? = null,
)

@Serializable
data class ExportHistoryOperation(
  val operationId: String,
  val timestampEpochMs: Long,
  val destinationLabel: String,
  val accountName: String?,
  val accountType: String?,
  val isSyncableAccount: Boolean = false,
  val groupName: String? = null,
  val createdCount: Int = 0,
  val updatedCount: Int = 0,
  val skippedCount: Int = 0,
  val failedCount: Int = 0,
  val cancelled: Boolean = false,
  val undoneAtEpochMs: Long? = null,
  val records: List<ExportedContactRecord> = emptyList(),
)

@Serializable
data class ExportPreferencesSnapshot(
  val preferredAccount: ExportAccountDestination? = null,
  val namingPresetName: String = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS.name,
  val customNamingTemplate: String = ExportNamingPreset.NAME_SERVICE_BATCH_BRACKETS.template,
  val preferredGroupByAccountKey: Map<String, String> = emptyMap(),
)

@Serializable
data class ExportHistoryState(
  val deviceInstallationId: String = "",
  val operations: List<ExportHistoryOperation> = emptyList(),
  val preferences: ExportPreferencesSnapshot = ExportPreferencesSnapshot(),
)

data class UndoEligibilityPlan(
  val eligibleRecords: List<ExportedContactRecord>,
  val modifiedOrPreservedCount: Int,
  val updatedNotRevertedCount: Int,
  val unverifiableOrMissingCount: Int,
  val isExpired: Boolean,
)

data class UndoExecutionSummary(
  val removedCount: Int,
  val preservedCount: Int,
  val failedCount: Int,
)

data class ExportExecutionSummary(
  val operationId: String,
  val createdCount: Int,
  val updatedCount: Int,
  val alreadySavedCount: Int,
  val skippedConflictsCount: Int,
  val photosExportedCount: Int,
  val photosPreservedCount: Int,
  val photoFailuresCount: Int,
  val failedCount: Int,
  val cancelled: Boolean,
  val destinationLabel: String,
  val groupName: String?,
  val groupWarning: String? = null,
  val failedProfileIds: List<String> = emptyList(),
  val skippedProfileIds: List<String> = emptyList(),
  val issueMessages: List<String> = emptyList(),
)
