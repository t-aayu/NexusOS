package com.nexus.prm.data.roster

import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.PersonProfile
import com.nexus.prm.data.PhotoUtils
import java.io.File
import java.io.InputStream

data class RosterValidationReport(
  val sourceFileName: String,
  val schemaVersion: Int?,
  val totalContacts: Int = 0,
  val validContacts: Int = 0,
  val invalidContacts: Int = 0,
  val availablePhotos: Int = 0,
  val missingPhotos: Int = 0,
  val corruptPhotos: Int = 0,
  val missingPhones: Int = 0,
  val duplicatePhonesCount: Int = 0,
  val duplicateEmailsCount: Int = 0,
  val rankEntriesCount: Int = 0,
  val possibleConflictsCount: Int = 0,
  val errors: List<String> = emptyList(),
  val warnings: List<String> = emptyList(),
  val observations: List<String> = emptyList(),
) {
  val canContinueToImport: Boolean
    get() = errors.isEmpty() && validContacts > 0
}

object RosterStandaloneValidator {
  /**
   * Validates a roster ZIP or JSON stream without modifying the NexusOS directory,
   * and guarantees temporary extraction files are cleaned up before returning.
   */
  fun validateStream(
    input: InputStream,
    sourceFileName: String,
    tempParentDir: File,
    existingProfiles: List<PersonProfile> = emptyList(),
    imageValidator: (File) -> Boolean = { file ->
      RosterArchiveParser.hasValidImageHeader(file) && PhotoUtils.isDecodableImageFile(file)
    },
  ): RosterValidationReport {
    var session: ParsedRosterSession? = null
    return try {
      session = RosterArchiveParser.parseStream(
        input = input,
        sourceFileName = sourceFileName,
        tempParentDir = tempParentDir,
        imageValidator = imageValidator,
      )

      val contacts = session.contacts
      val errors = mutableListOf<String>()
      val warnings = mutableListOf<String>()
      val observations = mutableListOf<String>()

      val invalid = contacts.filter { it.invalidReason != null }
      val valid = contacts.filter { it.invalidReason == null }
      val availablePhotos = contacts.count { it.photoStatus == RosterPhotoStatus.AVAILABLE }
      val missingPhotos = contacts.count { it.photoStatus == RosterPhotoStatus.MISSING }
      val corruptPhotos = contacts.count { it.photoStatus == RosterPhotoStatus.CORRUPT }
      val noPhotoProvided = contacts.count { it.photoStatus == RosterPhotoStatus.NOT_PROVIDED }
      val missingPhones = valid.count { it.phones.isEmpty() }

      // Count duplicate phones & emails within the archive itself
      val phoneOwners = hashMapOf<String, MutableSet<Int>>()
      val emailOwners = hashMapOf<String, MutableSet<Int>>()
      var rankEntries = 0

      for (c in valid) {
        for (p in c.phones) {
          val canonicalKey = RosterImportEngine.canonicalPhoneVariants(p).minByOrNull { it.length }
          if (canonicalKey != null) {
            phoneOwners.getOrPut(canonicalKey) { linkedSetOf() }.add(c.index)
          }
        }
        for (e in c.emails) {
          val norm = DuplicateMatcher.normalizeEmail(e)
          if (norm.isNotEmpty()) {
            emailOwners.getOrPut(norm) { linkedSetOf() }.add(c.index)
          }
        }
        val hasRank = c.otherDetails.lines().any { RosterImportEngine.parseUpscRankLine(it.trim()) != null }
        if (hasRank) rankEntries++
      }

      val dupPhones = phoneOwners.values.count { it.size > 1 }
      val dupEmails = emailOwners.values.count { it.size > 1 }

      // Check potential conflicts against existing NexusOS profiles (read-only)
      val previewItems = if (existingProfiles.isNotEmpty()) {
        RosterImportEngine.buildPreview(
          incomingContacts = contacts,
          existingProfiles = existingProfiles,
          bulkOptions = RosterBulkOptions(),
        )
      } else {
        emptyList()
      }
      val possibleConflicts = previewItems.count {
        it.classification == RosterContactClassification.CONFLICT ||
          it.classification == RosterContactClassification.AMBIGUOUS
      }

      if (valid.isEmpty()) {
        errors += "No valid contacts were found in this roster."
      }
      for (inv in invalid.take(10)) {
        warnings += "Row ${inv.index + 1}: Invalid record (${inv.invalidReason})."
      }
      if (corruptPhotos > 0) {
        warnings += "$corruptPhotos photograph(s) are corrupted or unreadable and will be skipped."
      }
      if (missingPhotos > 0) {
        warnings += "$missingPhotos referenced photograph(s) are missing from the archive."
      }
      if (dupPhones > 0) {
        warnings += "$dupPhones duplicate mobile number(s) detected across records in this file."
      }
      if (dupEmails > 0) {
        warnings += "$dupEmails duplicate email address(es) detected across records in this file."
      }
      if (possibleConflicts > 0) {
        warnings += "$possibleConflicts record(s) have conflicts or ambiguous matches with your existing NexusOS directory."
      }
      for (issue in session.photoIssues.take(6)) {
        warnings += issue
      }

      observations += "Schema version ${RosterImportLimits.SUPPORTED_SCHEMA_VERSION} verified."
      if (noPhotoProvided > 0) {
        observations += "$noPhotoProvided contact(s) do not specify a photograph."
      }
      if (missingPhones > 0) {
        observations += "$missingPhones valid contact(s) have no mobile number."
      }
      if (rankEntries > 0) {
        observations += "$rankEntries contact(s) include formatted UPSC rank entries."
      }

      RosterValidationReport(
        sourceFileName = sourceFileName,
        schemaVersion = RosterImportLimits.SUPPORTED_SCHEMA_VERSION,
        totalContacts = contacts.size,
        validContacts = valid.size,
        invalidContacts = invalid.size,
        availablePhotos = availablePhotos,
        missingPhotos = missingPhotos,
        corruptPhotos = corruptPhotos,
        missingPhones = missingPhones,
        duplicatePhonesCount = dupPhones,
        duplicateEmailsCount = dupEmails,
        rankEntriesCount = rankEntries,
        possibleConflictsCount = possibleConflicts,
        errors = errors,
        warnings = warnings.distinct(),
        observations = observations,
      )
    } catch (ex: RosterValidationException) {
      RosterValidationReport(
        sourceFileName = sourceFileName,
        schemaVersion = null,
        errors = listOf(ex.message ?: "Roster validation failed."),
      )
    } catch (t: Throwable) {
      RosterValidationReport(
        sourceFileName = sourceFileName,
        schemaVersion = null,
        errors = listOf(t.message ?: "Unexpected error validating roster file."),
      )
    } finally {
      session?.cleanup()
    }
  }
}
