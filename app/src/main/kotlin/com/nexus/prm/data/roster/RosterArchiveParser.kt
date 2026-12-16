package com.nexus.prm.data.roster

import com.nexus.prm.data.DuplicateMatcher
import com.nexus.prm.data.PhotoUtils
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class RosterValidationException(message: String, cause: Throwable? = null) :
  IllegalArgumentException(message, cause)

object RosterArchiveParser {
  private const val BUFFER_SIZE = 8 * 1024
  private const val ROSTER_JSON_NAME = "roster.json"

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = false
  }

  fun parseStream(
    input: InputStream,
    sourceFileName: String,
    tempParentDir: File,
    maxArchiveBytes: Long = RosterImportLimits.MAX_ARCHIVE_BYTES,
    maxExpandedBytes: Long = RosterImportLimits.MAX_EXPANDED_BYTES,
    maxJsonBytes: Int = RosterImportLimits.MAX_JSON_BYTES,
    maxPhotoBytes: Int = RosterImportLimits.MAX_PHOTO_BYTES,
    maxContacts: Int = RosterImportLimits.MAX_CONTACTS,
    imageValidator: (File) -> Boolean = { file ->
      hasValidImageHeader(file) && PhotoUtils.isDecodableImageFile(file)
    },
    onProgress: (String) -> Unit = {},
  ): ParsedRosterSession {
    onProgress("Reading roster...")
    val buffered = BufferedInputStream(input, BUFFER_SIZE)
    buffered.mark(16)
    val head = ByteArray(16)
    val headLen = buffered.read(head)
    if (headLen <= 0) {
      throw RosterValidationException("The selected file is empty.")
    }
    buffered.reset()

    val isZip = headLen >= 4 &&
      head[0] == 0x50.toByte() &&
      head[1] == 0x4B.toByte() &&
      (head[2] == 0x03.toByte() || head[2] == 0x05.toByte() || head[2] == 0x07.toByte())

    return if (isZip) {
      parseZipStream(
        input = buffered,
        sourceFileName = sourceFileName,
        tempParentDir = tempParentDir,
        maxArchiveBytes = maxArchiveBytes,
        maxExpandedBytes = maxExpandedBytes,
        maxJsonBytes = maxJsonBytes,
        maxPhotoBytes = maxPhotoBytes,
        maxContacts = maxContacts,
        imageValidator = imageValidator,
        onProgress = onProgress,
      )
    } else {
      val trimmedStart = head.copyOf(headLen).decodeToString().trimStart('\uFEFF', ' ', '\t', '\r', '\n')
      if (!trimmedStart.startsWith("{") && !sourceFileName.lowercase(Locale.ROOT).endsWith(".json")) {
        throw RosterValidationException("Unsupported file format. Please select a roster .zip or .json file.")
      }
      val jsonBytes = readBoundedBytes(
        input = buffered,
        maxBytes = minOf(maxJsonBytes.toLong(), maxArchiveBytes),
        label = "Roster JSON file",
      )
      parseRosterJson(
        jsonText = jsonBytes.decodeToString(),
        sourceFileName = sourceFileName,
        tempDir = null,
        extractedPhotos = emptyMap(),
        maxContacts = maxContacts,
        imageValidator = imageValidator,
        onProgress = onProgress,
      )
    }
  }

  private fun parseZipStream(
    input: InputStream,
    sourceFileName: String,
    tempParentDir: File,
    maxArchiveBytes: Long,
    maxExpandedBytes: Long,
    maxJsonBytes: Int,
    maxPhotoBytes: Int,
    maxContacts: Int,
    imageValidator: (File) -> Boolean,
    onProgress: (String) -> Unit,
  ): ParsedRosterSession {
    val stagingDir = File(tempParentDir, "roster_import_${UUID.randomUUID()}")
    if (!stagingDir.exists() && !stagingDir.mkdirs()) {
      throw RosterValidationException("Could not create temporary staging folder for roster import.")
    }
    val canonicalRoot = stagingDir.canonicalPath + File.separator

    try {
      val countedArchive = BoundedCountingInputStream(input, maxArchiveBytes, "Roster archive")
      var rosterJsonText: String? = null
      val extractedPhotos = linkedMapOf<String, File>()
      val seenEntriesLower = hashSetOf<String>()
      var entryCount = 0
      var totalExpanded = 0L

      ZipInputStream(countedArchive).use { zip ->
        while (true) {
          val entry: ZipEntry = try {
            zip.nextEntry ?: break
          } catch (zex: ZipException) {
            val msg = zex.message.orEmpty().lowercase(Locale.ROOT)
            if (msg.contains("encrypted") || msg.contains("password") || msg.contains("compression")) {
              throw RosterValidationException(
                "Encrypted or unsupported ZIP archives are not supported. Please provide an unencrypted ZIP roster.",
                zex,
              )
            }
            throw RosterValidationException("Invalid or corrupted ZIP archive.", zex)
          }

          entryCount++
          if (entryCount > RosterImportLimits.MAX_ZIP_ENTRIES) {
            throw RosterValidationException("Archive contains too many entries (limit ${RosterImportLimits.MAX_ZIP_ENTRIES}).")
          }

          val normalizedPath = normalizeArchiveEntryPath(entry.name)
          if (entry.isDirectory) {
            zip.closeEntry()
            continue
          }

          val lowerKey = normalizedPath.lowercase(Locale.ROOT)
          if (!seenEntriesLower.add(lowerKey)) {
            throw RosterValidationException("Archive contains duplicate or ambiguous entry '$normalizedPath'.")
          }

          val remainingExpanded = (maxExpandedBytes - totalExpanded).coerceAtLeast(0L)
          when {
            lowerKey == ROSTER_JSON_NAME -> {
              val limit = minOf(maxJsonBytes.toLong(), remainingExpanded)
              val bytes = readBoundedBytes(zip, limit, "roster.json")
              totalExpanded += bytes.size
              rosterJsonText = bytes.decodeToString()
            }
            isSupportedPhotoPath(normalizedPath) -> {
              val outFile = File(stagingDir, normalizedPath)
              if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                throw RosterValidationException("Unsafe archive path rejected: '$normalizedPath'.")
              }
              outFile.parentFile?.mkdirs()
              val limit = minOf(maxPhotoBytes.toLong(), remainingExpanded)
              val written = copyBoundedToFile(zip, outFile, limit, "Photograph '$normalizedPath'")
              totalExpanded += written
              extractedPhotos[normalizedPath] = outFile
            }
            else -> {
              // Ignore unrelated archive files safely while still respecting total expanded limit.
              totalExpanded += drainBounded(zip, remainingExpanded, "Archive entry '$normalizedPath'")
            }
          }
          zip.closeEntry()
        }
      }

      val jsonText = rosterJsonText
        ?: throw RosterValidationException("Archive is missing required roster.json file.")

      return parseRosterJson(
        jsonText = jsonText,
        sourceFileName = sourceFileName,
        tempDir = stagingDir,
        extractedPhotos = extractedPhotos,
        maxContacts = maxContacts,
        imageValidator = imageValidator,
        onProgress = onProgress,
      )
    } catch (t: Throwable) {
      runCatching { stagingDir.deleteRecursively() }
      if (t is RosterValidationException) throw t
      if (t is ZipException) {
        val msg = t.message.orEmpty().lowercase(Locale.ROOT)
        if (msg.contains("encrypted") || msg.contains("password")) {
          throw RosterValidationException("Encrypted ZIP archives are not supported.", t)
        }
        throw RosterValidationException("Invalid or corrupted ZIP archive.", t)
      }
      throw RosterValidationException(t.message ?: "Failed to read roster archive.", t)
    }
  }

  private fun parseRosterJson(
    jsonText: String,
    sourceFileName: String,
    tempDir: File?,
    extractedPhotos: Map<String, File>,
    maxContacts: Int,
    imageValidator: (File) -> Boolean,
    onProgress: (String) -> Unit,
  ): ParsedRosterSession {
    val cleanedJson = jsonText.trimStart('\uFEFF')
    val archive = try {
      json.decodeFromString<RosterArchiveJson>(cleanedJson)
    } catch (ex: SerializationException) {
      throw RosterValidationException("Malformed roster.json format. Please check the JSON syntax.", ex)
    } catch (ex: IllegalArgumentException) {
      throw RosterValidationException("Malformed roster.json content.", ex)
    }

    val version = archive.version
      ?: throw RosterValidationException("Missing schema 'version' field in roster.json.")
    if (version != RosterImportLimits.SUPPORTED_SCHEMA_VERSION) {
      throw RosterValidationException(
        "Unsupported roster schema version $version. Supported version: ${RosterImportLimits.SUPPORTED_SCHEMA_VERSION}.",
      )
    }

    val rawContacts = archive.contacts
      ?: throw RosterValidationException("Missing 'contacts' array in roster.json.")
    if (rawContacts.size > maxContacts) {
      throw RosterValidationException(
        "Roster contains ${rawContacts.size} contacts, which exceeds the limit of $maxContacts.",
      )
    }

    onProgress("Validating ${rawContacts.size} contacts and photographs...")
    val photoIssues = mutableListOf<String>()
    val parsedContacts = rawContacts.mapIndexed { idx, raw ->
      val name = raw.name?.trim().orEmpty()
      val phones = raw.phones.map { it.trim() }.filter { it.isNotEmpty() }
      val emails = raw.emails.map { it.trim() }.filter { it.isNotEmpty() }
      val tags = raw.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }

      val rawPhotoPath = raw.photoPath?.trim()?.takeIf { it.isNotEmpty() }
      var resolvedPhotoFile: File? = null
      val photoStatus: RosterPhotoStatus = if (rawPhotoPath == null) {
        RosterPhotoStatus.NOT_PROVIDED
      } else {
        val normalizedPhoto = runCatching { normalizeArchiveEntryPath(rawPhotoPath) }.getOrNull()
        val file = normalizedPhoto?.let { extractedPhotos[it] }
        when {
          normalizedPhoto == null -> {
            photoIssues += "Row ${idx + 1}: invalid photo_path '$rawPhotoPath'."
            RosterPhotoStatus.MISSING
          }
          file == null || !file.exists() -> {
            photoIssues += "Row ${idx + 1}: referenced photo '$normalizedPhoto' not found in archive."
            RosterPhotoStatus.MISSING
          }
          !imageValidator(file) -> {
            photoIssues += "Row ${idx + 1}: photo '$normalizedPhoto' is unreadable or corrupted."
            RosterPhotoStatus.CORRUPT
          }
          else -> {
            resolvedPhotoFile = file
            RosterPhotoStatus.AVAILABLE
          }
        }
      }

      val phoneWarnings = phones.mapNotNull { detectPhoneWarning(it) }
      val invalidReason = when {
        name.isEmpty() -> "Missing contact name"
        else -> null
      }

      ParsedRosterContact(
        index = idx,
        rowKey = "roster-$idx",
        name = name,
        phones = phones,
        emails = emails,
        service = raw.service?.trim().orEmpty(),
        serviceBatch = raw.serviceBatch?.trim().orEmpty(),
        fcBatch = raw.fcBatch?.trim().orEmpty(),
        trainingGroup = raw.trainingGroup?.trim().orEmpty(),
        cadre = raw.cadre?.trim().orEmpty(),
        designation = raw.designation?.trim().orEmpty(),
        organisation = raw.organisation?.trim().orEmpty(),
        category = raw.category?.trim().orEmpty(),
        tags = tags,
        photoPath = rawPhotoPath,
        photoFile = resolvedPhotoFile,
        photoStatus = photoStatus,
        otherDetails = raw.otherDetails?.trim().orEmpty(),
        sourcePage = raw.sourcePage,
        sourceRow = raw.sourceRow,
        phoneWarnings = phoneWarnings,
        invalidReason = invalidReason,
      )
    }

    return ParsedRosterSession(
      sourceFileName = sourceFileName,
      tempDir = tempDir,
      contacts = parsedContacts,
      photoIssues = photoIssues,
    )
  }

  internal fun normalizeArchiveEntryPath(rawPath: String): String {
    val trimmed = rawPath.trim()
    if (trimmed.isEmpty()) {
      throw RosterValidationException("Archive contains an empty entry path.")
    }
    if (trimmed.startsWith("/") || trimmed.startsWith("\\") || trimmed.contains(':')) {
      throw RosterValidationException("Unsafe absolute path in archive: '$trimmed'.")
    }
    val unified = trimmed.replace('\\', '/')
    val segments = unified.split('/')
    val cleanSegments = mutableListOf<String>()
    for (seg in segments) {
      if (seg.isEmpty() || seg == ".") continue
      if (seg == "..") {
        throw RosterValidationException("Unsafe parent-directory traversal in archive: '$trimmed'.")
      }
      cleanSegments += seg
    }
    if (cleanSegments.isEmpty()) {
      throw RosterValidationException("Invalid archive path: '$trimmed'.")
    }
    return cleanSegments.joinToString("/")
  }

  internal fun hasValidImageHeader(file: File): Boolean {
    if (!file.exists() || !file.isFile || file.length() < 4L) return false
    val header = ByteArray(12)
    val read = runCatching {
      FileInputStream(file).use { it.read(header) }
    }.getOrDefault(0)
    if (read < 4) return false

    // JPEG: FF D8 FF
    val isJpeg = header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()
    // PNG: 89 50 4E 47
    val isPng = header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
      header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
    // WebP: RIFF....WEBP
    val isWebp = read >= 12 &&
      header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
      header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
      header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
      header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
    return isJpeg || isPng || isWebp
  }

  private fun isSupportedPhotoPath(path: String): Boolean {
    val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return ext in RosterImportLimits.SUPPORTED_PHOTO_EXTENSIONS
  }

  private fun detectPhoneWarning(phone: String): String? {
    if (phone.any { it.isLetter() }) {
      return "Phone contains letters: '$phone'"
    }
    val digits = DuplicateMatcher.normalizePhone(phone)
    return when {
      digits.isEmpty() -> "Phone contains no digits: '$phone'"
      digits.length < 7 -> "Unusually short phone number (${digits.length} digits): '$phone'"
      digits.length > 15 -> "Unusually long phone number (${digits.length} digits): '$phone'"
      else -> null
    }
  }

  private fun readBoundedBytes(input: InputStream, maxBytes: Long, label: String): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(BUFFER_SIZE)
    var total = 0L
    while (true) {
      val read = input.read(buf)
      if (read < 0) break
      if (read == 0) continue
      total += read
      if (total > maxBytes) {
        throw RosterValidationException("$label exceeds the maximum allowed size (${formatLimit(maxBytes)}).")
      }
      out.write(buf, 0, read)
    }
    return out.toByteArray()
  }

  private fun copyBoundedToFile(input: InputStream, dest: File, maxBytes: Long, label: String): Long {
    var total = 0L
    val buf = ByteArray(BUFFER_SIZE)
    FileOutputStream(dest).use { out ->
      while (true) {
        val read = input.read(buf)
        if (read < 0) break
        if (read == 0) continue
        total += read
        if (total > maxBytes) {
          throw RosterValidationException("$label exceeds the maximum allowed size (${formatLimit(maxBytes)}).")
        }
        out.write(buf, 0, read)
      }
    }
    return total
  }

  private fun drainBounded(input: InputStream, maxBytes: Long, label: String): Long {
    var total = 0L
    val buf = ByteArray(BUFFER_SIZE)
    while (true) {
      val read = input.read(buf)
      if (read < 0) break
      if (read == 0) continue
      total += read
      if (total > maxBytes) {
        throw RosterValidationException("$label exceeds the maximum allowed size (${formatLimit(maxBytes)}).")
      }
    }
    return total
  }

  private fun formatLimit(bytes: Long): String {
    val mb = bytes / (1024L * 1024L)
    return if (mb >= 1L) "$mb MB" else "$bytes bytes"
  }

  private class BoundedCountingInputStream(
    private val delegate: InputStream,
    private val maxBytes: Long,
    private val label: String,
  ) : InputStream() {
    private var count = 0L

    override fun read(): Int {
      val b = delegate.read()
      if (b >= 0) {
        count++
        checkLimit()
      }
      return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
      val r = delegate.read(b, off, len)
      if (r > 0) {
        count += r
        checkLimit()
      }
      return r
    }

    private fun checkLimit() {
      if (count > maxBytes) {
        throw RosterValidationException("$label exceeds the maximum allowed size (${formatLimit(maxBytes)}).")
      }
    }
  }
}
