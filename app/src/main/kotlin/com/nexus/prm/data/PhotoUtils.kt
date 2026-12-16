package com.nexus.prm.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

object PhotoUtils {
  private const val MAX_DIMENSION_PX = 1024
  private const val JPEG_QUALITY = 88

  fun copyAndCompressFromUri(context: Context, uri: Uri): ByteArray? {
    val bitmap = decodeScaledBitmap(context, uri) ?: return null
    return compressBitmap(bitmap)
  }

  fun copyAndCompressFromFile(file: File): ByteArray? {
    if (!file.exists() || !file.isFile) return null
    val bitmap = decodeScaledBitmapFromFile(file, MAX_DIMENSION_PX) ?: return null
    return compressBitmap(bitmap)
  }

  fun decodeThumbnailFromFile(file: File, maxDimensionPx: Int = 128): Bitmap? {
    if (!file.exists() || !file.isFile) return null
    return runCatching { decodeScaledBitmapFromFile(file, maxDimensionPx) }.getOrNull()
  }

  fun isDecodableImageFile(file: File): Boolean {
    if (!file.exists() || !file.isFile || file.length() <= 0L) return false
    return runCatching {
      val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeFile(file.absolutePath, opts)
      opts.outWidth > 0 && opts.outHeight > 0
    }.getOrDefault(false)
  }

  private fun compressBitmap(bitmap: Bitmap): ByteArray {
    return try {
      ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        out.toByteArray()
      }
    } finally {
      bitmap.recycle()
    }
  }

  private fun decodeScaledBitmapFromFile(file: File, maxDimensionPx: Int): Bitmap? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val source = ImageDecoder.createSource(file)
      ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val maxSide = max(info.size.width, info.size.height)
        if (maxSide > maxDimensionPx) {
          val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
          decoder.setTargetSize(
            (info.size.width * scale).roundToInt().coerceAtLeast(1),
            (info.size.height * scale).roundToInt().coerceAtLeast(1),
          )
        }
        decoder.isMutableRequired = false
      }
    } else {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeFile(file.absolutePath, bounds)
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
      val maxSide = max(bounds.outWidth, bounds.outHeight)
      var sampleSize = 1
      while (maxSide / sampleSize > maxDimensionPx * 2) {
        sampleSize *= 2
      }
      val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
      BitmapFactory.decodeFile(file.absolutePath, opts)
    }
  }

  private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val source = ImageDecoder.createSource(context.contentResolver, uri)
      ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val maxSide = max(info.size.width, info.size.height)
        if (maxSide > MAX_DIMENSION_PX) {
          val scale = MAX_DIMENSION_PX.toFloat() / maxSide.toFloat()
          decoder.setTargetSize(
            (info.size.width * scale).roundToInt().coerceAtLeast(1),
            (info.size.height * scale).roundToInt().coerceAtLeast(1),
          )
        }
        decoder.isMutableRequired = false
      }
    } else {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
      }
      val maxSide = max(bounds.outWidth, bounds.outHeight)
      var sampleSize = 1
      while (maxSide / sampleSize > MAX_DIMENSION_PX * 2) {
        sampleSize *= 2
      }
      val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
      context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, opts)
      }
    }
  }
}
