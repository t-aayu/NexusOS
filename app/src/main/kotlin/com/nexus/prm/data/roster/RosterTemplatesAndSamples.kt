package com.nexus.prm.data.roster

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object RosterTemplatesAndSamples {
  const val JSON_TEMPLATE_FILENAME = "NexusOS_Roster_Template.json"
  const val CSV_TEMPLATE_FILENAME = "NexusOS_Roster_Template.csv"
  const val SAMPLE_ZIP_FILENAME = "NexusOS_Sample_Roster.zip"

  private val prettyJson = Json {
    prettyPrint = true
    encodeDefaults = true
  }

  fun buildJsonTemplate(): String {
    val sample = RosterArchiveJson(
      version = RosterImportLimits.SUPPORTED_SCHEMA_VERSION,
      contacts = listOf(
        RosterContactJson(
          name = "Example Officer",
          phones = listOf("9000000001"),
          emails = listOf("example@example.com"),
          service = "IAS",
          serviceBatch = "2026",
          cadre = "Bihar",
          fcBatch = "101st Foundation Course",
          designation = "Officer Trainee",
          organisation = "LBSNAA",
          category = "Fellow Officer",
          tags = listOf("LBSNAA", "Foundation Course"),
          trainingGroup = "Group A",
          otherDetails = "UPSC 2025 Rank 143",
          photoPath = null,
        ),
      ),
    )
    return prettyJson.encodeToString(sample)
  }

  fun buildCsvTemplate(): String = buildString {
    appendLine(
      "name,phone,email,service,service_batch,cadre,fc_batch,designation,organisation,category,tags,training_group,other_details,photo_filename,upsc_rank,examination_year",
    )
    appendLine(
      "\"Example Officer\",\"9000000001;9000000002\",\"example@example.com\",\"IAS\",\"2026\",\"Bihar\",\"101st Foundation Course\",\"Officer Trainee\",\"LBSNAA\",\"Fellow Officer\",\"LBSNAA;Foundation Course\",\"Group A\",\"Interested in rural development\",\"example_officer.jpg\",\"143\",\"2025\"",
    )
    appendLine(
      "\"Second Sample Officer\",\"9000000003\",\"second@example.com;second.alt@example.com\",\"IPS\",\"2026\",\"Maharashtra\",\"101st Foundation Course\",\"Officer Trainee\",\"LBSNAA\",\"Fellow Officer\",\"LBSNAA\",\"Group B\",\"\",\"\",\"\",\"\"",
    )
  }

  fun buildSampleArchiveJson(): RosterArchiveJson = RosterArchiveJson(
    version = RosterImportLimits.SUPPORTED_SCHEMA_VERSION,
    contacts = listOf(
      // 1. All supported professional information + photo
      RosterContactJson(
        name = "Aarav Deshmukh",
        phones = listOf("+91 90000 00001"),
        emails = listOf("aarav.deshmukh@example.org"),
        service = "IAS",
        serviceBatch = "2026",
        cadre = "Maharashtra",
        fcBatch = "101st Foundation Course",
        designation = "Officer Trainee",
        organisation = "LBSNAA",
        category = "Fellow Officer",
        tags = listOf("LBSNAA", "Sample"),
        trainingGroup = "Group A",
        otherDetails = "Public finance and infrastructure",
        photoPath = "photos/0001.jpg",
        sourcePage = 1,
        sourceRow = 1,
      ),
      // 2. Multiple mobile numbers + photo
      RosterContactJson(
        name = "Meera Nair",
        phones = listOf("9000000002", "+91 90000 00022"),
        emails = listOf("meera.nair@example.org"),
        service = "IPS",
        serviceBatch = "2026",
        cadre = "Kerala",
        fcBatch = "101st Foundation Course",
        photoPath = "photos/0002.jpg",
        sourcePage = 1,
        sourceRow = 2,
      ),
      // 3. Multiple email addresses, no photo
      RosterContactJson(
        name = "Rohan Kulkarni",
        phones = listOf("9000000003"),
        emails = listOf("rohan.k@example.org", "rohan.personal@example.net"),
        service = "IFS",
        serviceBatch = "2026",
        fcBatch = "101st Foundation Course",
        photoPath = null,
        sourcePage = 1,
        sourceRow = 3,
      ),
      // 4. Photograph (PNG) and UPSC rank
      RosterContactJson(
        name = "Ananya Verma",
        phones = listOf("9000000004"),
        emails = listOf("ananya.verma@example.org"),
        service = "IAS",
        serviceBatch = "2026",
        cadre = "Uttar Pradesh",
        fcBatch = "101st Foundation Course",
        otherDetails = "UPSC 2025 Rank 48",
        photoPath = "photos/0004.png",
        sourcePage = 1,
        sourceRow = 4,
      ),
      // 5. Without photograph or service details
      RosterContactJson(
        name = "Kabir Chatterjee",
        phones = listOf("9000000005"),
        photoPath = null,
        sourcePage = 1,
        sourceRow = 5,
      ),
    ),
  )

  fun writeSampleZip(outputStream: OutputStream) {
    val archiveJson = buildSampleArchiveJson()
    val jsonBytes = prettyJson.encodeToString(archiveJson).toByteArray(StandardCharsets.UTF_8)

    ZipOutputStream(outputStream).use { zip ->
      zip.putNextEntry(ZipEntry("roster.json"))
      zip.write(jsonBytes)
      zip.closeEntry()

      // Synthetic geometric avatar images (valid JPEG / PNG binaries)
      zip.putNextEntry(ZipEntry("photos/0001.jpg"))
      zip.write(generateSyntheticJpegBytes(r = 46, g = 109, b = 164))
      zip.closeEntry()

      zip.putNextEntry(ZipEntry("photos/0002.jpg"))
      zip.write(generateSyntheticJpegBytes(r = 56, g = 142, b = 108))
      zip.closeEntry()

      zip.putNextEntry(ZipEntry("photos/0004.png"))
      zip.write(generateSolidPngBytes(width = 64, height = 64, r = 138, g = 86, b = 172))
      zip.closeEntry()
    }
  }

  /**
   * Generates a valid, decodable 64x64 solid-colour PNG image purely in Kotlin
   * (works on both Android runtime and headless JVM unit tests).
   */
  internal fun generateSolidPngBytes(width: Int, height: Int, r: Int, g: Int, b: Int): ByteArray {
    val rawScanlines = ByteArrayOutputStream()
    for (y in 0 until height) {
      rawScanlines.write(0) // filter type None
      for (x in 0 until width) {
        val inRing = ((x - width / 2) * (x - width / 2) + (y - height / 2) * (y - height / 2)) < (width * width / 8)
        rawScanlines.write(if (inRing) (r + 50).coerceAtMost(255) else r)
        rawScanlines.write(if (inRing) (g + 50).coerceAtMost(255) else g)
        rawScanlines.write(if (inRing) (b + 50).coerceAtMost(255) else b)
      }
    }
    val compressed = deflateBytes(rawScanlines.toByteArray())

    val out = ByteArrayOutputStream()
    // PNG signature
    out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
    // IHDR
    val ihdr = ByteArrayOutputStream().apply {
      writeIntBE(width)
      writeIntBE(height)
      write(8) // bit depth
      write(2) // RGB
      write(0) // compression
      write(0) // filter
      write(0) // interlace
    }.toByteArray()
    writePngChunk(out, "IHDR", ihdr)
    writePngChunk(out, "IDAT", compressed)
    writePngChunk(out, "IEND", ByteArray(0))
    return out.toByteArray()
  }

  /**
   * Generates a minimal valid baseline JPEG image (1x1 colour pixel) on JVM/Android,
   * or encodes via Android Bitmap if available. Using a valid minimal JPEG ensures
   * both BitmapFactory.decodeFile() on Android and magic-byte header checks succeed.
   */
  internal fun generateSyntheticJpegBytes(r: Int, g: Int, b: Int): ByteArray {
    // Try Android Bitmap JPEG encoding for a crisp 64x64 geometric avatar when running on Android
    val androidEncoded = runCatching {
      val bitmap = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(bitmap)
      canvas.drawRGB(r, g, b)
      val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(
          (r + 60).coerceAtMost(255),
          (g + 60).coerceAtMost(255),
          (b + 60).coerceAtMost(255),
        )
      }
      canvas.drawCircle(32f, 32f, 18f, paint)
      val baos = ByteArrayOutputStream()
      val ok = bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, baos)
      bitmap.recycle()
      if (ok && baos.size() > 16) baos.toByteArray() else null
    }.getOrNull()
    if (androidEncoded != null) return androidEncoded

    // Headless JVM fallback: minimal valid 1x1 baseline JPEG
    return MINIMAL_VALID_JPEG_BYTES.copyOf()
  }

  private fun deflateBytes(input: ByteArray): ByteArray {
    val deflater = Deflater()
    deflater.setInput(input)
    deflater.finish()
    val out = ByteArrayOutputStream()
    val buf = ByteArray(1024)
    while (!deflater.finished()) {
      val count = deflater.deflate(buf)
      if (count > 0) out.write(buf, 0, count)
    }
    deflater.end()
    return out.toByteArray()
  }

  private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
    val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
    out.writeIntBE(data.size)
    out.write(typeBytes)
    out.write(data)
    val crc = CRC32().apply {
      update(typeBytes)
      update(data)
    }.value.toInt()
    out.writeIntBE(crc)
  }

  private fun ByteArrayOutputStream.writeIntBE(v: Int) {
    write((v ushr 24) and 0xFF)
    write((v ushr 16) and 0xFF)
    write((v ushr 8) and 0xFF)
    write(v and 0xFF)
  }

  // Standard minimal valid 1x1 baseline JPEG (160 bytes)
  private val MINIMAL_VALID_JPEG_BYTES: ByteArray = byteArrayOf(
    0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46,
    0x49, 0x46, 0x00, 0x01, 0x01, 0x01, 0x00, 0x48, 0x00, 0x48, 0x00, 0x00,
    0xFF.toByte(), 0xDB.toByte(), 0x00, 0x43, 0x00,
    0x03, 0x02, 0x02, 0x03, 0x02, 0x02, 0x03, 0x03, 0x03, 0x03, 0x04, 0x03, 0x03, 0x04, 0x05, 0x08,
    0x05, 0x05, 0x04, 0x04, 0x05, 0x0A, 0x07, 0x07, 0x06, 0x08, 0x0C, 0x0A, 0x0C, 0x0C, 0x0B, 0x0A,
    0x0B, 0x0B, 0x0D, 0x0E, 0x12, 0x10, 0x0D, 0x0E, 0x11, 0x0E, 0x0B, 0x0B, 0x10, 0x16, 0x10, 0x11,
    0x13, 0x14, 0x15, 0x15, 0x15, 0x0C, 0x0F, 0x17, 0x18, 0x16, 0x14, 0x18, 0x12, 0x14, 0x15, 0x14,
    0xFF.toByte(), 0xC0.toByte(), 0x00, 0x0B, 0x08, 0x00, 0x01, 0x00, 0x01, 0x01, 0x01, 0x11, 0x00,
    0xFF.toByte(), 0xC4.toByte(), 0x00, 0x14, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
    0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x09,
    0xFF.toByte(), 0xC4.toByte(), 0x00, 0x14, 0x10, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
    0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
    0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00, 0xD2.toByte(), 0xCF.toByte(), 0x20,
    0xFF.toByte(), 0xD9.toByte(),
  )
}
