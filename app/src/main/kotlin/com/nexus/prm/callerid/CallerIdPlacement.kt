package com.nexus.prm.callerid

import android.content.Context
import android.content.res.Configuration
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CallerIdPlacementPreset(
  val label: String,
  val normalizedY: Float?,
) {
  TOP("Top", 0.0f),
  UPPER_MIDDLE("Upper middle", 0.22f),
  CENTRE("Centre", 0.50f),
  LOWER_MIDDLE("Lower middle", 0.75f),
  BOTTOM("Bottom", 1.0f),
  CUSTOM("Custom", null),
}

enum class CallerIdHorizontalAlignment(
  val label: String,
  val normalizedX: Float,
) {
  LEFT("Left", 0.0f),
  CENTRE("Centre", 0.5f),
  RIGHT("Right", 1.0f),
}

data class CallerIdPlacement(
  val normalizedX: Float = 0.5f,
  val normalizedY: Float = DEFAULT_NORMALIZED_Y,
) {
  fun sanitized(): CallerIdPlacement {
    val sx = if (normalizedX.isFinite()) normalizedX.coerceIn(0f, 1f) else 0.5f
    val sy = if (normalizedY.isFinite()) normalizedY.coerceIn(0f, 1f) else DEFAULT_NORMALIZED_Y
    return CallerIdPlacement(sx, sy)
  }

  companion object {
    const val DEFAULT_NORMALIZED_X = 0.5f
    const val DEFAULT_NORMALIZED_Y = 0.06f
    val DEFAULT = CallerIdPlacement(DEFAULT_NORMALIZED_X, DEFAULT_NORMALIZED_Y)
  }
}

data class CallerIdPlacementConfig(
  val portrait: CallerIdPlacement? = null,
  val landscape: CallerIdPlacement? = null,
)

object CallerIdPlacementMath {
  private const val PRESET_TOLERANCE = 0.035f

  fun toNormalized(
    cardLeft: Int,
    cardTop: Int,
    safeLeft: Int,
    safeTop: Int,
    safeRight: Int,
    safeBottom: Int,
    cardWidth: Int,
    cardHeight: Int,
  ): CallerIdPlacement {
    val availableWidth = (safeRight - safeLeft - cardWidth).coerceAtLeast(0)
    val availableHeight = (safeBottom - safeTop - cardHeight).coerceAtLeast(0)

    val normX = if (availableWidth > 0) {
      ((cardLeft - safeLeft).toFloat() / availableWidth.toFloat()).coerceIn(0f, 1f)
    } else {
      0.5f
    }
    val normY = if (availableHeight > 0) {
      ((cardTop - safeTop).toFloat() / availableHeight.toFloat()).coerceIn(0f, 1f)
    } else {
      0f
    }
    return CallerIdPlacement(normX, normY).sanitized()
  }

  fun toPixelCoordinates(
    placement: CallerIdPlacement,
    safeLeft: Int,
    safeTop: Int,
    safeRight: Int,
    safeBottom: Int,
    cardWidth: Int,
    cardHeight: Int,
  ): Pair<Int, Int> {
    val clean = placement.sanitized()
    val availableWidth = (safeRight - safeLeft - cardWidth).coerceAtLeast(0)
    val availableHeight = (safeBottom - safeTop - cardHeight).coerceAtLeast(0)

    val x = (safeLeft + clean.normalizedX * availableWidth).roundToInt()
      .coerceIn(safeLeft, safeLeft + availableWidth)
    val y = (safeTop + clean.normalizedY * availableHeight).roundToInt()
      .coerceIn(safeTop, safeTop + availableHeight)
    return x to y
  }

  fun resolveForOrientation(
    config: CallerIdPlacementConfig,
    isLandscape: Boolean,
  ): CallerIdPlacement? {
    return if (isLandscape) {
      config.landscape?.sanitized() ?: config.portrait?.sanitized()
    } else {
      config.portrait?.sanitized()
    }
  }

  fun inferPreset(placement: CallerIdPlacement?): CallerIdPlacementPreset {
    if (placement == null) return CallerIdPlacementPreset.TOP
    val y = placement.sanitized().normalizedY
    return CallerIdPlacementPreset.entries.firstOrNull { preset ->
      val py = preset.normalizedY
      py != null && abs(y - py) <= PRESET_TOLERANCE
    } ?: CallerIdPlacementPreset.CUSTOM
  }

  fun formatReadableSummary(placement: CallerIdPlacement?): String {
    if (placement == null) return "Top centre (default)"
    val clean = placement.sanitized()
    val preset = inferPreset(clean)
    val hLabel = when {
      clean.normalizedX <= 0.15f -> "left"
      clean.normalizedX >= 0.85f -> "right"
      abs(clean.normalizedX - 0.5f) <= 0.15f -> "centre"
      else -> null
    }
    return when {
      preset == CallerIdPlacementPreset.CUSTOM || hLabel == null -> "Custom position"
      preset == CallerIdPlacementPreset.CENTRE && hLabel == "centre" -> "Centre"
      preset == CallerIdPlacementPreset.UPPER_MIDDLE && hLabel == "centre" -> "Upper middle"
      preset == CallerIdPlacementPreset.LOWER_MIDDLE && hLabel == "centre" -> "Lower middle"
      else -> "${preset.label} $hLabel"
    }
  }
}

object CallerIdPlacementPreferences {
  private const val PREFS_NAME = "nexus_caller_id_prefs"
  private const val KEY_PORTRAIT_SET = "placement_portrait_set"
  private const val KEY_PORTRAIT_X = "placement_portrait_x"
  private const val KEY_PORTRAIT_Y = "placement_portrait_y"
  private const val KEY_LANDSCAPE_SET = "placement_landscape_set"
  private const val KEY_LANDSCAPE_X = "placement_landscape_x"
  private const val KEY_LANDSCAPE_Y = "placement_landscape_y"
  private const val KEY_LAST_PRESENTATION = "caller_id_last_presentation_result"

  fun loadConfig(context: Context): CallerIdPlacementConfig {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val portrait = if (prefs.getBoolean(KEY_PORTRAIT_SET, false)) {
      readSafePlacement(prefs, KEY_PORTRAIT_X, KEY_PORTRAIT_Y)
    } else null
    val landscape = if (prefs.getBoolean(KEY_LANDSCAPE_SET, false)) {
      readSafePlacement(prefs, KEY_LANDSCAPE_X, KEY_LANDSCAPE_Y)
    } else null
    return CallerIdPlacementConfig(portrait = portrait, landscape = landscape)
  }

  fun saveConfig(context: Context, config: CallerIdPlacementConfig) {
    val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
    if (config.portrait != null) {
      val clean = config.portrait.sanitized()
      editor.putBoolean(KEY_PORTRAIT_SET, true)
      editor.putFloat(KEY_PORTRAIT_X, clean.normalizedX)
      editor.putFloat(KEY_PORTRAIT_Y, clean.normalizedY)
    } else {
      editor.putBoolean(KEY_PORTRAIT_SET, false)
      editor.remove(KEY_PORTRAIT_X)
      editor.remove(KEY_PORTRAIT_Y)
    }
    if (config.landscape != null) {
      val clean = config.landscape.sanitized()
      editor.putBoolean(KEY_LANDSCAPE_SET, true)
      editor.putFloat(KEY_LANDSCAPE_X, clean.normalizedX)
      editor.putFloat(KEY_LANDSCAPE_Y, clean.normalizedY)
    } else {
      editor.putBoolean(KEY_LANDSCAPE_SET, false)
      editor.remove(KEY_LANDSCAPE_X)
      editor.remove(KEY_LANDSCAPE_Y)
    }
    editor.apply()
  }

  fun resetAll(context: Context) {
    saveConfig(context, CallerIdPlacementConfig(portrait = null, landscape = null))
  }

  fun formatSummary(context: Context): String {
    val config = loadConfig(context)
    val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val active = CallerIdPlacementMath.resolveForOrientation(config, isLandscape)
    return CallerIdPlacementMath.formatReadableSummary(active)
  }

  fun recordLastPresentationResult(context: Context, result: String) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(KEY_LAST_PRESENTATION, result)
      .apply()
  }

  fun getLastPresentationResult(context: Context): String =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getString(KEY_LAST_PRESENTATION, null)
      ?.takeIf { it.isNotBlank() }
      ?: "None recorded"

  private fun readSafePlacement(
    prefs: android.content.SharedPreferences,
    xKey: String,
    yKey: String,
  ): CallerIdPlacement? {
    return runCatching {
      val x = prefs.getFloat(xKey, Float.NaN)
      val y = prefs.getFloat(yKey, Float.NaN)
      if (!x.isFinite() || !y.isFinite()) null else CallerIdPlacement(x, y).sanitized()
    }.getOrNull()
  }
}
