package com.nexus.prm.data.export

import com.nexus.prm.data.DirectoryRepository
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class AndroidContactsExporter(
  private val repository: DirectoryRepository,
  private val gateway: AndroidContactsGateway,
  private val historyStore: AndroidExportHistoryStore,
) {
  suspend fun executeExport(
    previewItems: List<ExportPreviewItem>,
    destination: ExportAccountDestination,
    fieldSelection: ExportFieldSelection,
    groupTitle: String? = null,
    cancelFlag: AtomicBoolean = AtomicBoolean(false),
    onProgress: (message: String, done: Int, total: Int) -> Unit = { _, _, _ -> },
  ): ExportExecutionSummary = withContext(Dispatchers.IO) {
    val operationId = UUID.randomUUID().toString()
    val toProcess = previewItems.filter {
      it.selected && it.isEligibleForExport && !it.hasUnresolvedConflict && it.action != ExportItemAction.SKIP
    }

    val alreadySavedCount = previewItems.count { it.classification == ExportClassification.ALREADY_SAVED }
    val skippedConflictsCount = previewItems.count {
      (it.classification == ExportClassification.CONFLICT || it.classification == ExportClassification.AMBIGUOUS) &&
        (!it.selected || it.action == ExportItemAction.SKIP || it.hasUnresolvedConflict)
    }
    val skippedIds = previewItems
      .filter { it !in toProcess && it.classification != ExportClassification.ALREADY_SAVED }
      .map { it.profile.id }

    if (toProcess.isEmpty()) {
      return@withContext ExportExecutionSummary(
        operationId = operationId,
        createdCount = 0,
        updatedCount = 0,
        alreadySavedCount = alreadySavedCount,
        skippedConflictsCount = skippedConflictsCount,
        photosExportedCount = 0,
        photosPreservedCount = 0,
        photoFailuresCount = 0,
        failedCount = 0,
        cancelled = false,
        destinationLabel = destination.displayLabel,
        groupName = groupTitle?.takeIf { it.isNotBlank() },
        skippedProfileIds = skippedIds,
      )
    }

    if (!gateway.hasWritePermission()) {
      return@withContext ExportExecutionSummary(
        operationId = operationId,
        createdCount = 0,
        updatedCount = 0,
        alreadySavedCount = alreadySavedCount,
        skippedConflictsCount = skippedConflictsCount,
        photosExportedCount = 0,
        photosPreservedCount = 0,
        photoFailuresCount = 0,
        failedCount = toProcess.size,
        cancelled = false,
        destinationLabel = destination.displayLabel,
        groupName = groupTitle?.takeIf { it.isNotBlank() },
        failedProfileIds = toProcess.map { it.profile.id },
        skippedProfileIds = skippedIds,
        issueMessages = listOf("WRITE_CONTACTS permission is required to export contacts."),
      )
    }

    var resolvedGroupId: Long? = null
    var groupWarning: String? = null
    val trimmedGroup = groupTitle?.trim().orEmpty()
    if (trimmedGroup.isNotEmpty()) {
      onProgress("Preparing Android Contacts group...", 0, toProcess.size)
      val groupInfo = runCatching { gateway.findOrCreateGroup(destination, trimmedGroup) }.getOrNull()
      if (groupInfo != null) {
        resolvedGroupId = groupInfo.groupId
      } else {
        groupWarning = "Group '$trimmedGroup' could not be created for this account; contacts were exported without group assignment."
      }
    }

    val records = mutableListOf<ExportedContactRecord>()
    val failedIds = mutableListOf<String>()
    val issueMessages = mutableListOf<String>()
    if (groupWarning != null) issueMessages += groupWarning

    var created = 0
    var updated = 0
    var photosExported = 0
    var photosPreserved = 0
    var photoFailures = 0
    var cancelled = false

    val latestLinks = historyStore.latestLinkByProfileId()

    for ((idx, item) in toProcess.withIndex()) {
      if (cancelFlag.get()) {
        cancelled = true
        break
      }
      currentCoroutineContext().ensureActive()

      if (!gateway.hasWritePermission()) {
        failedIds += item.profile.id
        issueMessages += "Contacts permission was revoked during export."
        records += ExportedContactRecord(
          profileId = item.profile.id,
          rawContactId = null,
          contactId = null,
          lookupKey = null,
          accountName = destination.accountName,
          accountType = destination.accountType,
          outcome = ExportRecordOutcome.FAILED,
          fingerprint = item.fingerprint,
          failureReason = "Contacts permission revoked",
        )
        continue
      }

      onProgress("Saving ${idx + 1} of ${toProcess.size} contacts...", idx + 1, toProcess.size)

      try {
        when (item.action) {
          ExportItemAction.CREATE_NEW, ExportItemAction.CREATE_SEPARATE -> {
            val selectedPhones = if (fieldSelection.includePhones) {
              item.profile.resolvedPhones().filter { it.value in item.selectedPhones }
            } else emptyList()
            val selectedEmails = if (fieldSelection.includeEmails) {
              item.profile.resolvedEmails().filter { it.value in item.selectedEmails }
            } else emptyList()

            val currentPosting = item.profile.currentPosting()
            val org = if (fieldSelection.includeOrganisation) {
              currentPosting?.organisation?.trim()?.takeIf { it.isNotEmpty() } ?: item.profile.organisation.trim()
            } else null
            val desig = if (fieldSelection.includeDesignation) {
              currentPosting?.designation?.trim()?.takeIf { it.isNotEmpty() } ?: item.profile.designation.trim()
            } else null

            val photoBytes = if (fieldSelection.includePhoto && !item.profile.photoFileName.isNullOrBlank()) {
              repository.loadPhotoBytes(item.profile.photoFileName)
            } else null

            val resolvedCreateName = item.customDisplayName?.takeIf { it.isNotBlank() } ?: item.proposedDisplayName
            val writeRes = gateway.createContact(
              ContactWriteRequest(
                destination = destination,
                displayName = resolvedCreateName,
                phones = selectedPhones,
                emails = selectedEmails,
                organisation = org?.takeIf { it.isNotBlank() },
                designation = desig?.takeIf { it.isNotBlank() },
                notes = item.proposedNotesSection,
                photoBytes = photoBytes,
                groupId = resolvedGroupId,
              ),
            )
            created++
            if (writeRes.photoWritten) photosExported++
            writeRes.photoError?.let {
              photoFailures++
              issueMessages += "${item.profile.name}: $it"
            }
            writeRes.groupWarning?.let { issueMessages += it }

            records += ExportedContactRecord(
              profileId = item.profile.id,
              rawContactId = writeRes.rawContactId,
              contactId = writeRes.contactId,
              lookupKey = writeRes.lookupKey,
              accountName = destination.accountName,
              accountType = destination.accountType,
              outcome = ExportRecordOutcome.CREATED,
              fingerprint = item.fingerprint,
              exportedNotesSection = item.proposedNotesSection,
              postExportVersion = writeRes.postWriteVersion,
              exportedDisplayName = item.proposedDisplayName,
            )
          }

          ExportItemAction.UPDATE_EXISTING -> {
            val targetRawId = item.targetRawContactId ?: item.matchedRawContact?.rawContactId
            val liveTarget = targetRawId?.let { gateway.readRawContactById(it) }
            if (liveTarget == null || liveTarget.isReadOnly) {
              failedIds += item.profile.id
              issueMessages += "${item.profile.name}: Target Android contact is unavailable or read-only."
              records += ExportedContactRecord(
                profileId = item.profile.id,
                rawContactId = targetRawId,
                contactId = null,
                lookupKey = null,
                accountName = destination.accountName,
                accountType = destination.accountType,
                outcome = ExportRecordOutcome.FAILED,
                fingerprint = item.fingerprint,
                failureReason = "Target contact unavailable or read-only",
              )
              continue
            }

            val updateName = when {
              !item.customDisplayName.isNullOrBlank() -> item.customDisplayName.trim()
              item.fieldChoices[ExportConflictField.NAME] == ExportFieldChoice.USE_NEXUS -> item.proposedDisplayName
              else -> null
            }

            val currentPosting = item.profile.currentPosting()
            val incomingOrg = if (fieldSelection.includeOrganisation) {
              currentPosting?.organisation?.trim()?.takeIf { it.isNotEmpty() } ?: item.profile.organisation.trim()
            } else ""
            val incomingDesig = if (fieldSelection.includeDesignation) {
              currentPosting?.designation?.trim()?.takeIf { it.isNotEmpty() } ?: item.profile.designation.trim()
            } else ""

            val shouldUpdateOrg = incomingOrg.isNotEmpty() && (
              liveTarget.organisation.isBlank() ||
                item.fieldChoices[ExportConflictField.ORGANISATION] == ExportFieldChoice.USE_NEXUS
              )
            val shouldUpdateDesig = incomingDesig.isNotEmpty() && (
              liveTarget.designation.isBlank() ||
                item.fieldChoices[ExportConflictField.DESIGNATION] == ExportFieldChoice.USE_NEXUS
              )
            val finalOrg = if (shouldUpdateOrg || shouldUpdateDesig) {
              if (shouldUpdateOrg) incomingOrg else liveTarget.organisation
            } else null
            val finalDesig = if (shouldUpdateOrg || shouldUpdateDesig) {
              if (shouldUpdateDesig) incomingDesig else liveTarget.designation
            } else null

            val notesAnalysis = AndroidNotesFormatter.analyzeNotesMerge(
              existingNotes = liveTarget.notes,
              incomingNexusSection = item.proposedNotesSection,
              lastExportedSection = latestLinks[item.profile.id]?.exportedNotesSection,
            )
            val finalNotes = when (notesAnalysis.status) {
              AndroidNotesFormatter.NotesMergeStatus.APPEND_NEW_SECTION,
              AndroidNotesFormatter.NotesMergeStatus.UPDATE_UNMODIFIED_SECTION,
              -> notesAnalysis.mergedNotes
              AndroidNotesFormatter.NotesMergeStatus.CONFLICT_MANUALLY_EDITED ->
                if (item.fieldChoices[ExportConflictField.NOTES] == ExportFieldChoice.USE_NEXUS) {
                  notesAnalysis.mergedNotes
                } else null
              AndroidNotesFormatter.NotesMergeStatus.NO_CHANGE -> null
            }

            val phonesToAppend = item.phonesToAdd.filter { it.value in item.selectedPhones }
            val emailsToAppend = item.emailsToAdd.filter { it.value in item.selectedEmails }

            val wantsPhoto = fieldSelection.includePhoto &&
              !item.profile.photoFileName.isNullOrBlank() &&
              (!liveTarget.hasPhoto || item.fieldChoices[ExportConflictField.PHOTO] == ExportFieldChoice.USE_NEXUS)
            val photoBytes = if (wantsPhoto) repository.loadPhotoBytes(item.profile.photoFileName) else null
            if (!wantsPhoto && liveTarget.hasPhoto) photosPreserved++

            val groupToAdd = resolvedGroupId?.takeIf { it !in liveTarget.groupIds }

            val writeRes = gateway.updateContact(
              ContactUpdateRequest(
                rawContactId = liveTarget.rawContactId,
                updateDisplayName = updateName,
                phonesToAppend = phonesToAppend,
                emailsToAppend = emailsToAppend,
                updateOrganisation = finalOrg,
                updateDesignation = finalDesig,
                updateNotes = finalNotes,
                photoBytesToWrite = photoBytes,
                groupIdToAdd = groupToAdd,
              ),
            )
            updated++
            if (writeRes.photoWritten) photosExported++
            writeRes.photoError?.let {
              photoFailures++
              issueMessages += "${item.profile.name}: $it"
            }
            writeRes.groupWarning?.let { issueMessages += it }

            records += ExportedContactRecord(
              profileId = item.profile.id,
              rawContactId = writeRes.rawContactId,
              contactId = writeRes.contactId,
              lookupKey = writeRes.lookupKey,
              accountName = liveTarget.accountName,
              accountType = liveTarget.accountType,
              outcome = ExportRecordOutcome.UPDATED,
              fingerprint = item.fingerprint,
              exportedNotesSection = if (finalNotes != null) item.proposedNotesSection else latestLinks[item.profile.id]?.exportedNotesSection,
              postExportVersion = writeRes.postWriteVersion,
              exportedDisplayName = updateName ?: liveTarget.displayName,
            )
          }

          ExportItemAction.SKIP -> Unit
        }
      } catch (c: CancellationException) {
        cancelled = true
        break
      } catch (t: Throwable) {
        failedIds += item.profile.id
        issueMessages += "${item.profile.name}: ${t.message ?: "Provider error"}"
        records += ExportedContactRecord(
          profileId = item.profile.id,
          rawContactId = item.targetRawContactId,
          contactId = null,
          lookupKey = null,
          accountName = destination.accountName,
          accountType = destination.accountType,
          outcome = ExportRecordOutcome.FAILED,
          fingerprint = item.fingerprint,
          failureReason = t.message ?: "Provider error",
        )
      }
    }

    // Persist export history even on partial completion or cancellation so retries can reconcile cleanly
    if (records.isNotEmpty()) {
      historyStore.recordOperation(
        ExportHistoryOperation(
          operationId = operationId,
          timestampEpochMs = System.currentTimeMillis(),
          destinationLabel = destination.displayLabel,
          accountName = destination.accountName,
          accountType = destination.accountType,
          isSyncableAccount = destination.isSyncable,
          groupName = trimmedGroup.takeIf { it.isNotEmpty() && groupWarning == null },
          createdCount = created,
          updatedCount = updated,
          skippedCount = alreadySavedCount + skippedConflictsCount,
          failedCount = failedIds.size,
          cancelled = cancelled,
          records = records,
        ),
      )
    }

    ExportExecutionSummary(
      operationId = operationId,
      createdCount = created,
      updatedCount = updated,
      alreadySavedCount = alreadySavedCount,
      skippedConflictsCount = skippedConflictsCount,
      photosExportedCount = photosExported,
      photosPreservedCount = photosPreserved,
      photoFailuresCount = photoFailures,
      failedCount = failedIds.size,
      cancelled = cancelled,
      destinationLabel = destination.displayLabel,
      groupName = trimmedGroup.takeIf { it.isNotEmpty() && groupWarning == null },
      groupWarning = groupWarning,
      failedProfileIds = failedIds,
      skippedProfileIds = skippedIds,
      issueMessages = issueMessages,
    )
  }

  suspend fun executeSafeUndo(
    operation: ExportHistoryOperation,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): UndoExecutionSummary = withContext(Dispatchers.IO) {
    val currentRaws = gateway.readAllRawContacts()
    val plan = AndroidExportEngine.evaluateUndoEligibility(operation, currentRaws, nowEpochMs)
    if (plan.isExpired || plan.eligibleRecords.isEmpty()) {
      return@withContext UndoExecutionSummary(
        removedCount = 0,
        preservedCount = plan.modifiedOrPreservedCount + plan.updatedNotRevertedCount + plan.unverifiableOrMissingCount,
        failedCount = 0,
      )
    }

    var removed = 0
    var failed = 0
    for (rec in plan.eligibleRecords) {
      val rawId = rec.rawContactId ?: continue
      if (gateway.deleteRawContact(rawId)) {
        removed++
      } else {
        failed++
      }
    }
    if (removed > 0) {
      historyStore.markOperationUndone(operation.operationId, nowEpochMs)
    }
    UndoExecutionSummary(
      removedCount = removed,
      preservedCount = plan.modifiedOrPreservedCount + plan.updatedNotRevertedCount + plan.unverifiableOrMissingCount,
      failedCount = failed,
    )
  }
}
