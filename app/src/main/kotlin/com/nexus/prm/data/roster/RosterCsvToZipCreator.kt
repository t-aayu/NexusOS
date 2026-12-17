package com.nexus.prm.data.roster

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class CsvPhotoSource(
  val fileName: String,
  val readBytes: () -> ByteArray?,
)

data class CsvCommonDefaults(
  val serviceBatch: String = "",
  val fcBatch: String = "",
  val category: String = "",
  val organisation: String = "",
  val tags: List<String> = emptyList(),
)

data class CsvDraftContact(
  val rowNumber: Int,
  val contact: RosterContactJson,
  val matchedPhotoBytes: ByteArray? = null,
  val archivePhotoPath: String? = null,
  val warnings: List<String> = emptyList(),
)

data class CsvToZipDraftResult(
  val headers: List<String> = emptyList(),
  val contacts: List<CsvDraftContact> = emptyList(),
  val errors: List<String> = emptyList(),
  val warnings: List<String> = emptyList(),
  val missingPhotoFiles: List<String> = emptyList(),
  val duplicatePhotoFilenames: List<String> = emptyList(),
  val unreadablePhotos: List<String> = emptyList(),
  val unsupportedPhotoFormats: List<String> = emptyList(),
  val unreferencedPhotos: List<String> = emptyList(),
  val rankConflictRows: List<String> = emptyList(),
  val fatalError: String? = null,
)

object RosterCsvToZipCreator {
  val SUPPORTED_FIELDS: List<String> = listOf(
    "name",
    "phone",
    "email",
    "service",
    "service_batch",
    "cadre",
    "fc_batch",
    "designation",
    "organisation",
    "category",
    "tags",
    "training_group",
    "other_details",
    "photo_filename",
    "upsc_rank",
    "examination_year",
  )

  private val prettyJson = Json {
    prettyPrint = true
    encodeDefaults = true
  }

  fun detectHeaders(csvText: String): List<String> {
    val clean = csvText.removePrefix("\uFEFF")
    if (clean.isBlank()) return emptyList()
    val records = parseRfc4180Records(clean)
    val first = records.firstOrNull() ?: return emptyList()
    if (first.error != null) return emptyList()
    return first.fields.map { it.trim() }
  }

  fun defaultColumnMapping(headers: List<String>): Map<String, Int> {
    val map = linkedMapOf<String, Int>()
    headers.forEachIndexed { idx, raw ->
      val key = raw.trim().lowercase(Locale.ROOT).replace(" ", "_")
      val canonical = when (key) {
        "name", "full_name", "officer_name" -> "name"
        "phone", "phones", "mobile", "mobile_number", "phone_number" -> "phone"
        "email", "emails", "email_address" -> "email"
        "service" -> "service"
        "service_batch", "batch" -> "service_batch"
        "cadre" -> "cadre"
        "fc_batch", "foundation_course", "foundation_course_batch" -> "fc_batch"
        "designation", "title", "role" -> "designation"
        "organisation", "organization", "org" -> "organisation"
        "category" -> "category"
        "tags", "tag" -> "tags"
        "training_group" -> "training_group"
        "other_details", "notes", "details" -> "other_details"
        "photo_filename", "photo", "photo_file", "image" -> "photo_filename"
        "upsc_rank", "rank" -> "upsc_rank"
        "examination_year", "exam_year" -> "examination_year"
        else -> null
      }
      if (canonical != null && canonical !in map) {
        map[canonical] = idx
      }
    }
    return map
  }

  fun buildDraft(
    csvText: String,
    columnMapping: Map<String, Int>? = null,
    defaults: CsvCommonDefaults = CsvCommonDefaults(),
    photoSources: List<CsvPhotoSource> = emptyList(),
  ): CsvToZipDraftResult {
    val clean = csvText.removePrefix("\uFEFF")
    if (clean.isBlank()) {
      return CsvToZipDraftResult(fatalError = "The selected CSV file is empty.")
    }

    val records = parseRfc4180Records(clean)
    if (records.isEmpty()) {
      return CsvToZipDraftResult(fatalError = "No rows found in the CSV file.")
    }
    val headerRow = records.first()
    if (headerRow.error != null) {
      return CsvToZipDraftResult(fatalError = "CSV header error: ${headerRow.error}")
    }
    val headers = headerRow.fields.map { it.trim() }
    val mapping = columnMapping ?: defaultColumnMapping(headers)
    if ("name" !in mapping) {
      return CsvToZipDraftResult(
        headers = headers,
        fatalError = "A 'name' column mapping is required.",
      )
    }

    // Index supplied photos by exact lowercased filename and detect duplicates
    val photosByLower = linkedMapOf<String, MutableList<CsvPhotoSource>>()
    for (src in photoSources) {
      val key = src.fileName.trim().lowercase(Locale.ROOT)
      if (key.isNotEmpty()) {
        photosByLower.getOrPut(key) { mutableListOf() }.add(src)
      }
    }
    val duplicatePhotoFilenames = photosByLower.filterValues { it.size > 1 }.keys.sorted()
    val referencedPhotoKeys = hashSetOf<String>()

    val contacts = mutableListOf<CsvDraftContact>()
    val errors = mutableListOf<String>()
    val warnings = mutableListOf<String>()
    val missingPhotoFiles = mutableListOf<String>()
    val unreadablePhotos = mutableListOf<String>()
    val unsupportedPhotoFormats = mutableListOf<String>()
    val rankConflictRows = mutableListOf<String>()

    if (duplicatePhotoFilenames.isNotEmpty()) {
      warnings += "Duplicate photograph filenames in folder: ${duplicatePhotoFilenames.joinToString(", ")}"
    }

    var photoCounter = 0

    for (idx in 1 until records.size) {
      val row = records[idx]
      if (row.error != null) {
        errors += "Row ${row.lineNumber}: ${row.error}"
        continue
      }
      if (row.fields.all { it.isBlank() }) continue

      fun col(key: String): String {
        val cIdx = mapping[key] ?: return ""
        return row.fields.getOrNull(cIdx)?.trim().orEmpty()
      }

      val name = col("name")
      if (name.isEmpty()) {
        errors += "Row ${row.lineNumber}: Missing required name."
        continue
      }

      val rowWarnings = mutableListOf<String>()
      val phones = splitMultiValue(col("phone"))
      val emails = splitMultiValue(col("email"))
      val rowTags = splitMultiValue(col("tags"))
      val combinedTags = (rowTags + defaults.tags).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }

      val service = col("service")
      val serviceBatch = col("service_batch").ifEmpty { defaults.serviceBatch.trim() }
      val cadre = col("cadre")
      val fcBatch = col("fc_batch").ifEmpty { defaults.fcBatch.trim() }
      val designation = col("designation")
      val organisation = col("organisation").ifEmpty { defaults.organisation.trim() }
      val category = col("category").ifEmpty { defaults.category.trim() }
      val trainingGroup = col("training_group")
      var otherDetails = col("other_details")

      // Rank generation: only when BOTH upsc_rank and examination_year are explicitly provided
      val rawRank = col("upsc_rank").filter { it.isDigit() }
      val rawExamYear = col("examination_year").filter { it.isDigit() }
      if (rawRank.isNotEmpty() && rawExamYear.length == 4) {
        val rankLine = "UPSC $rawExamYear Rank $rawRank"
        val existingLines = otherDetails.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val existingRanksForYear = existingLines.mapNotNull { RosterImportEngine.parseUpscRankLine(it) }
          .filter { it.year == rawExamYear.toInt() }
        when {
          existingRanksForYear.any { it.rank == rawRank.toInt() } -> {
            // Identical rank already present — preserve without duplicating
          }
          existingRanksForYear.isNotEmpty() -> {
            val conflictMsg = "Row ${row.lineNumber} ($name): Conflicting UPSC $rawExamYear rank in other_details vs upsc_rank ($rawRank); existing other_details preserved for review."
            rankConflictRows += conflictMsg
            rowWarnings += conflictMsg
            warnings += conflictMsg
          }
          else -> {
            otherDetails = if (otherDetails.isBlank()) rankLine else "$otherDetails\n$rankLine"
          }
        }
      } else if (rawRank.isNotEmpty() && rawExamYear.isEmpty()) {
        val msg = "Row ${row.lineNumber} ($name): upsc_rank provided without examination_year; rank was not generated (examination year is never derived from service_batch)."
        rowWarnings += msg
        warnings += msg
      }

      // Exact photograph matching by photo_filename
      val photoFilename = col("photo_filename")
      var matchedBytes: ByteArray? = null
      var archivePhotoPath: String? = null
      if (photoFilename.isNotEmpty()) {
        val key = photoFilename.lowercase(Locale.ROOT)
        referencedPhotoKeys += key
        val ext = photoFilename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in RosterImportLimits.SUPPORTED_PHOTO_EXTENSIONS) {
          unsupportedPhotoFormats += photoFilename
          rowWarnings += "Unsupported photo format: $photoFilename"
          warnings += "Row ${row.lineNumber}: Unsupported photo format '$photoFilename'."
        } else {
          val matches = photosByLower[key]
          when {
            matches == null || matches.isEmpty() -> {
              missingPhotoFiles += photoFilename
              rowWarnings += "Missing photo file: $photoFilename"
              warnings += "Row ${row.lineNumber}: Photo file '$photoFilename' not found."
            }
            matches.size > 1 -> {
              rowWarnings += "Duplicate photo filename: $photoFilename (skipped to avoid mismatch)"
              warnings += "Row ${row.lineNumber}: Multiple files named '$photoFilename'; skipped."
            }
            else -> {
              val bytes = runCatching { matches.single().readBytes() }.getOrNull()
              if (bytes == null || bytes.isEmpty() || !hasValidImageMagic(bytes)) {
                unreadablePhotos += photoFilename
                rowWarnings += "Unreadable photo: $photoFilename"
                warnings += "Row ${row.lineNumber}: Photo '$photoFilename' is unreadable or corrupted."
              } else {
                photoCounter++
                val safeExt = if (ext == "jpeg") "jpg" else ext
                archivePhotoPath = "photos/${photoCounter.toString().padStart(4, '0')}.$safeExt"
                matchedBytes = bytes
              }
            }
          }
        }
      }

      val contactJson = RosterContactJson(
        name = name,
        phones = phones,
        emails = emails,
        service = service.takeIf { it.isNotEmpty() },
        serviceBatch = serviceBatch.takeIf { it.isNotEmpty() },
        cadre = cadre.takeIf { it.isNotEmpty() },
        fcBatch = fcBatch.takeIf { it.isNotEmpty() },
        designation = designation.takeIf { it.isNotEmpty() },
        organisation = organisation.takeIf { it.isNotEmpty() },
        category = category.takeIf { it.isNotEmpty() },
        tags = combinedTags,
        trainingGroup = trainingGroup.takeIf { it.isNotEmpty() },
        otherDetails = otherDetails.takeIf { it.isNotEmpty() },
        photoPath = archivePhotoPath,
        sourceRow = row.lineNumber,
      )
      contacts += CsvDraftContact(
        rowNumber = row.lineNumber,
        contact = contactJson,
        matchedPhotoBytes = matchedBytes,
        archivePhotoPath = archivePhotoPath,
        warnings = rowWarnings,
      )
    }

    val unreferencedPhotos = photoSources
      .map { it.fileName }
      .filter { it.trim().lowercase(Locale.ROOT) !in referencedPhotoKeys }
      .distinct()
      .sorted()

    if (unreferencedPhotos.isNotEmpty()) {
      warnings += "${unreferencedPhotos.size} photograph file(s) in the selected folder were not referenced by any CSV row."
    }

    return CsvToZipDraftResult(
      headers = headers,
      contacts = contacts,
      errors = errors,
      warnings = warnings,
      missingPhotoFiles = missingPhotoFiles.distinct(),
      duplicatePhotoFilenames = duplicatePhotoFilenames,
      unreadablePhotos = unreadablePhotos.distinct(),
      unsupportedPhotoFormats = unsupportedPhotoFormats.distinct(),
      unreferencedPhotos = unreferencedPhotos,
      rankConflictRows = rankConflictRows,
    )
  }

  /**
   * Writes a valid NexusOS Roster ZIP archive and immediately validates it with
   * [RosterArchiveParser.parseStream] before returning.
   */
  fun writeAndValidateZip(
    draft: CsvToZipDraftResult,
    outputStream: OutputStream,
    tempValidationDir: File,
    imageValidator: (File) -> Boolean = { file -> RosterArchiveParser.hasValidImageHeader(file) },
  ): Int {
    if (draft.contacts.isEmpty()) {
      throw RosterValidationException("No valid contacts available to write to roster ZIP.")
    }
    val archiveJson = RosterArchiveJson(
      version = RosterImportLimits.SUPPORTED_SCHEMA_VERSION,
      contacts = draft.contacts.map { it.contact },
    )
    val jsonBytes = prettyJson.encodeToString(archiveJson).toByteArray(StandardCharsets.UTF_8)

    val buffer = ByteArrayOutputStream()
    ZipOutputStream(buffer).use { zip ->
      zip.putNextEntry(ZipEntry("roster.json"))
      zip.write(jsonBytes)
      zip.closeEntry()

      for (item in draft.contacts) {
        val path = item.archivePhotoPath
        val bytes = item.matchedPhotoBytes
        if (path != null && bytes != null) {
          zip.putNextEntry(ZipEntry(path))
          zip.write(bytes)
          zip.closeEntry()
        }
      }
    }

    val zipBytes = buffer.toByteArray()
    // Validate the generated archive through the authoritative parser before declaring success
    val session = RosterArchiveParser.parseStream(
      input = ByteArrayInputStream(zipBytes),
      sourceFileName = "generated_roster.zip",
      tempParentDir = tempValidationDir,
      imageValidator = imageValidator,
    )
    try {
      outputStream.write(zipBytes)
      outputStream.flush()
      return session.contacts.size
    } finally {
      session.cleanup()
    }
  }

  private fun splitMultiValue(raw: String): List<String> =
    raw.split(';', '|')
      .map { it.trim() }
      .filter { it.isNotEmpty() }

  private fun hasValidImageMagic(bytes: ByteArray): Boolean {
    if (bytes.size < 12) return false
    val isJpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
    val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
      bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
    val isWebp = bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
      bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
      bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
      bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
    return isJpeg || isPng || isWebp
  }

  private data class ParsedRecord(
    val lineNumber: Int,
    val fields: List<String>,
    val error: String? = null,
  )

  private fun parseRfc4180Records(text: String): List<ParsedRecord> {
    val result = mutableListOf<ParsedRecord>()
    val fields = mutableListOf<String>()
    val current = StringBuilder()
    var inQuotes = false
    var i = 0
    var lineNum = 1
    var recordStartLine = 1

    while (i < text.length) {
      val c = text[i]
      if (inQuotes) {
        if (c == '"') {
          if (i + 1 < text.length && text[i + 1] == '"') {
            current.append('"')
            i += 2
            continue
          } else {
            inQuotes = false
            i++
            continue
          }
        } else {
          if (c == '\n') lineNum++
          current.append(c)
          i++
          continue
        }
      } else {
        when (c) {
          '"' -> {
            if (current.isEmpty()) {
              inQuotes = true
            } else {
              current.append(c)
            }
            i++
          }
          ',' -> {
            fields += current.toString()
            current.clear()
            i++
          }
          '\r', '\n' -> {
            fields += current.toString()
            current.clear()
            result += ParsedRecord(recordStartLine, fields.toList())
            fields.clear()
            if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i += 2 else i++
            lineNum++
            recordStartLine = lineNum
          }
          else -> {
            current.append(c)
            i++
          }
        }
      }
    }

    if (inQuotes) {
      result += ParsedRecord(recordStartLine, emptyList(), "Unterminated quoted CSV field")
    } else if (current.isNotEmpty() || fields.isNotEmpty()) {
      fields += current.toString()
      result += ParsedRecord(recordStartLine, fields.toList())
    }
    return result
  }
}
