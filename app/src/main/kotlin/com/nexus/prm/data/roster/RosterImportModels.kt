package com.nexus.prm.data.roster

import com.nexus.prm.data.PersonProfile
import java.io.File
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object RosterImportLimits {
  const val SUPPORTED_SCHEMA_VERSION = 1
  const val MAX_ARCHIVE_BYTES: Long = 100L * 1024 * 1024 // 100 MB
  const val MAX_EXPANDED_BYTES: Long = 300L * 1024 * 1024 // 300 MB
  const val MAX_CONTACTS: Int = 5_000
  const val MAX_PHOTO_BYTES: Int = 10 * 1024 * 1024 // 10 MB
  const val MAX_JSON_BYTES: Int = 20 * 1024 * 1024 // 20 MB
  const val MAX_ZIP_ENTRIES: Int = 10_000
  val SUPPORTED_PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
}

@Serializable
data class RosterArchiveJson(
  val version: Int? = null,
  val contacts: List<RosterContactJson>? = null,
)

@Serializable
data class RosterContactJson(
  val name: String? = null,
  val phones: List<String> = emptyList(),
  val emails: List<String> = emptyList(),
  val service: String? = null,
  @SerialName("service_batch") val serviceBatch: String? = null,
  @SerialName("fc_batch") val fcBatch: String? = null,
  @SerialName("training_group") val trainingGroup: String? = null,
  val cadre: String? = null,
  val designation: String? = null,
  val organisation: String? = null,
  val category: String? = null,
  val tags: List<String> = emptyList(),
  @SerialName("photo_path") val photoPath: String? = null,
  @SerialName("other_details") val otherDetails: String? = null,
  @SerialName("source_page") val sourcePage: Int? = null,
  @SerialName("source_row") val sourceRow: Int? = null,
)

enum class RosterPhotoStatus {
  AVAILABLE,
  NOT_PROVIDED,
  MISSING,
  CORRUPT,
}

data class ParsedRosterContact(
  val index: Int,
  val rowKey: String,
  val name: String,
  val phones: List<String>,
  val emails: List<String>,
  val service: String,
  val serviceBatch: String,
  val fcBatch: String,
  val trainingGroup: String,
  val cadre: String,
  val designation: String,
  val organisation: String,
  val category: String,
  val tags: List<String>,
  val photoPath: String?,
  val photoFile: File?,
  val photoStatus: RosterPhotoStatus,
  val otherDetails: String,
  val sourcePage: Int?,
  val sourceRow: Int?,
  val phoneWarnings: List<String> = emptyList(),
  val invalidReason: String? = null,
)

data class ParsedRosterSession(
  val sourceFileName: String,
  val tempDir: File?,
  val contacts: List<ParsedRosterContact>,
  val photoIssues: List<String>,
) {
  val photosAvailableCount: Int
    get() = contacts.count { it.photoStatus == RosterPhotoStatus.AVAILABLE }

  val photosUnavailableCount: Int
    get() = contacts.count { it.photoStatus != RosterPhotoStatus.AVAILABLE }

  fun cleanup() {
    tempDir?.let { dir ->
      runCatching { dir.deleteRecursively() }
    }
  }
}

enum class RosterContactClassification {
  NEW,
  SAFE_UPDATE,
  UP_TO_DATE,
  CONFLICT,
  AMBIGUOUS,
  INVALID,
}

enum class RosterConflictField(val label: String) {
  NAME("Name"),
  SERVICE("Service"),
  SERVICE_BATCH("Service batch"),
  CADRE("Cadre"),
  DESIGNATION("Designation"),
  ORGANISATION("Organisation"),
  CATEGORY("Category"),
  UPSC_RANK("UPSC Rank"),
  PHOTO("Photo"),
}

enum class RosterRankStatus(val label: String) {
  ADDED("Added"),
  PRESERVED("Preserved"),
  SKIPPED("Skipped"),
  REPLACED("Replaced after confirmation"),
  CONFLICT("Conflict — review"),
}

data class UpscRankLine(
  val year: Int,
  val rank: Int,
  val rawLine: String,
)

enum class FieldChoice {
  KEEP_EXISTING,
  USE_IMPORTED,
}

enum class RosterItemAction {
  CREATE_NEW,
  MERGE,
  IMPORT_SEPARATE,
  SKIP,
}

data class FieldDifference(
  val field: RosterConflictField,
  val existingValue: String,
  val incomingValue: String,
)

data class RosterPreviewItem(
  val incoming: ParsedRosterContact,
  val classification: RosterContactClassification,
  val matchedProfile: PersonProfile? = null,
  val candidateProfiles: List<PersonProfile> = emptyList(),
  val matchReason: String = "",
  val differences: List<FieldDifference> = emptyList(),
  val newPhonesToAdd: List<String> = emptyList(),
  val newEmailsToAdd: List<String> = emptyList(),
  val newTagsToAdd: List<String> = emptyList(),
  val otherDetailsLinesToAdd: List<String> = emptyList(),
  val rankPreviewLine: String? = null,
  val rankStatus: RosterRankStatus? = null,
  val willAddPhoto: Boolean = false,
  val hasPhotoConflict: Boolean = false,
  val duplicateWithinRosterOfIndex: Int? = null,
  val issueMessage: String? = null,
  // User-editable resolution state
  val selected: Boolean = false,
  val action: RosterItemAction = RosterItemAction.SKIP,
  val targetProfileId: String? = null,
  val fieldChoices: Map<RosterConflictField, FieldChoice> = emptyMap(),
  val customName: String? = null,
  val separateImportConfirmed: Boolean = false,
) {
  val isEligibleForImport: Boolean
    get() = classification != RosterContactClassification.INVALID &&
      classification != RosterContactClassification.UP_TO_DATE

  val hasUnresolvedConflict: Boolean
    get() = when (classification) {
      RosterContactClassification.AMBIGUOUS ->
        action == RosterItemAction.MERGE && targetProfileId == null
      RosterContactClassification.CONFLICT ->
        action == RosterItemAction.MERGE &&
          differences.any { it.field !in fieldChoices }
      else -> false
    }
}

data class RosterBulkOptions(
  val category: String = "",
  val tags: List<String> = emptyList(),
  val existingGroupId: String? = null,
  val newGroupName: String = "",
  val serviceBatch: String = "",
  val fcBatch: String = "",
  val importPhotos: Boolean = true,
  val fillMissingInfo: Boolean = true,
  val preserveExistingPhotos: Boolean = true,
  val preserveExistingFields: Boolean = true,
)

data class RosterCommitOperation(
  val rowKey: String,
  val existingProfileId: String?,
  val profile: PersonProfile,
  val photoFileToImport: File?,
  val replaceExistingPhoto: Boolean,
  val isNew: Boolean,
)

data class RosterCommitResult(
  val addedCount: Int,
  val updatedCount: Int,
  val importedProfileIds: List<String>,
  val photosImportedCount: Int,
  val existingPhotosPreservedCount: Int,
  val photosUnavailableCount: Int,
  val failedCount: Int,
  val issueMessages: List<String>,
  val safetyBackupPath: String?,
)

data class RosterImportSummary(
  val addedCount: Int,
  val updatedCount: Int,
  val alreadyUpToDateCount: Int,
  val skippedConflictsCount: Int,
  val photosImportedCount: Int,
  val existingPhotosPreservedCount: Int,
  val photosUnavailableCount: Int,
  val failedCount: Int,
  val importedProfileIds: List<String>,
  val skippedRowKeys: List<String>,
  val issueMessages: List<String>,
  val safetyBackupPath: String?,
)
