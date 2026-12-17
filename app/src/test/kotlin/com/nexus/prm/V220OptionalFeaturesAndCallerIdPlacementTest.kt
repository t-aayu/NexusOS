package com.nexus.prm

import com.nexus.prm.callerid.CallerIdPlacement
import com.nexus.prm.callerid.CallerIdPlacementConfig
import com.nexus.prm.callerid.CallerIdPlacementMath
import com.nexus.prm.callerid.CallerIdPlacementPreset
import com.nexus.prm.data.DiagnosticsReportBuilder
import com.nexus.prm.data.DiagnosticsSnapshot
import com.nexus.prm.data.OptionalFeature
import com.nexus.prm.data.OptionalFeatureState
import com.nexus.prm.data.OptionalFeatureStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V220OptionalFeaturesAndCallerIdPlacementTest {

  private class FakeOptionalFeatureStore(
    initial: OptionalFeatureState = OptionalFeatureState(),
  ) : OptionalFeatureStore {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<OptionalFeatureState> = _state.asStateFlow()

    override fun setFeatureEnabled(feature: OptionalFeature, enabled: Boolean) {
      val cur = _state.value
      _state.value = when (feature) {
        OptionalFeature.ROSTER_IMPORT -> cur.copy(rosterImportEnabled = enabled)
        OptionalFeature.CSV_DIRECTORY_CREATOR -> cur.copy(csvDirectoryCreatorEnabled = enabled)
        OptionalFeature.ANDROID_CONTACTS_BULK_EXPORT -> cur.copy(androidContactsBulkExportEnabled = enabled)
        OptionalFeature.ADVANCED_DATA_MANAGEMENT -> cur.copy(advancedDataManagementEnabled = enabled)
        OptionalFeature.DEVELOPER_DIAGNOSTICS -> cur.copy(developerDiagnosticsEnabled = enabled)
      }
    }

    override fun disableAll() {
      _state.value = OptionalFeatureState()
    }
  }

  // ==================== PART A: OPTIONAL FEATURES & DIAGNOSTICS ====================

  @Test
  fun optionalFeatures_allFiveDisabledByDefault_independentToggles_andDisableAll() {
    val store = FakeOptionalFeatureStore()
    val initial = store.state.value
    assertEquals(5, initial.totalCount)
    assertEquals(0, initial.enabledCount)
    OptionalFeature.entries.forEach { feature ->
      assertFalse(initial.isEnabled(feature))
    }

    // Enable 2 independently
    store.setFeatureEnabled(OptionalFeature.ROSTER_IMPORT, true)
    store.setFeatureEnabled(OptionalFeature.DEVELOPER_DIAGNOSTICS, true)
    assertEquals(2, store.state.value.enabledCount)
    assertTrue(store.state.value.rosterImportEnabled)
    assertTrue(store.state.value.developerDiagnosticsEnabled)
    assertFalse(store.state.value.csvDirectoryCreatorEnabled)
    assertFalse(store.state.value.androidContactsBulkExportEnabled)
    assertFalse(store.state.value.advancedDataManagementEnabled)

    // Disable one
    store.setFeatureEnabled(OptionalFeature.ROSTER_IMPORT, false)
    assertEquals(1, store.state.value.enabledCount)
    assertFalse(store.state.value.rosterImportEnabled)
    assertTrue(store.state.value.developerDiagnosticsEnabled)

    // Disable all
    store.disableAll()
    assertEquals(0, store.state.value.enabledCount)
    OptionalFeature.entries.forEach { feature ->
      assertFalse(store.state.value.isEnabled(feature))
    }
  }

  @Test
  fun diagnosticsReport_containsTechnicalMetricsOnly_andZeroPersonalInformation() {
    val snapshot = DiagnosticsSnapshot(
      versionName = "2.2.0",
      versionCode = 32L,
      buildType = "debug",
      androidVersion = "Android 15 (API 35)",
      deviceModel = "Google Pixel",
      schemaVersion = 3,
      totalContacts = 652,
      totalPhotos = 638,
      totalTags = 12,
      totalCategories = 4,
      totalGroups = 3,
      missingPhotoReferences = 0,
      directoryStorageBytes = 512_000L,
      photoStorageBytes = 12_500_000L,
      autoBackupEnabled = true,
      lastSuccessfulBackupLabel = "17 Dec 2026, 3:15 AM",
      lastBackupFailureCategory = "None",
      backupDestinationAvailable = true,
      retainedBackupsCount = 7,
      backupStorageBytes = 4_200_000L,
      callerIdEnabled = true,
      callScreeningRoleHeld = true,
      contactsPermissionGranted = true,
      overlayPermissionGranted = true,
      savedCardPositionSummary = "Upper middle",
      screenDimensions = "1080x2400 (2.75x)",
      systemTheme = "Dark",
      lastPresentationResult = "Overlay displayed",
      grantedPermissions = listOf("READ_CONTACTS", "SYSTEM_ALERT_WINDOW"),
      optionalPermissions = listOf("WRITE_CONTACTS"),
    )

    val report = DiagnosticsReportBuilder.formatSanitisedReport(snapshot)
    assertTrue(report.contains("Version: 2.2.0 (32)"))
    assertTrue(report.contains("Total contacts: 652"))
    assertTrue(report.contains("Saved card position: Upper middle"))
    assertFalse(report.contains("98765"))
    assertFalse(report.contains("@"))
    assertFalse(report.contains("Rank"))
    assertFalse(report.contains("Rahul"))
  }

  // ==================== PART B: CALLER ID PLACEMENT MATH ====================

  @Test
  fun callerIdPlacement_presets_bounds_zeroRange_corruptFallback_cutouts_andFontScaling() {
    // 1. Default when unconfigured
    val emptyConfig = CallerIdPlacementConfig()
    assertNull(CallerIdPlacementMath.resolveForOrientation(emptyConfig, isLandscape = false))
    assertEquals("Top centre (default)", CallerIdPlacementMath.formatReadableSummary(null))

    // 2. All 5 vertical presets + custom
    val safeLeft = 60
    val safeTop = 120 // status bar + cutout
    val safeRight = 1020
    val safeBottom = 2260 // above gesture nav bar
    val cardWidth = 900
    val cardHeight = 320

    val topPx = CallerIdPlacementMath.toPixelCoordinates(CallerIdPlacement(0.5f, 0.0f), safeLeft, safeTop, safeRight, safeBottom, cardWidth, cardHeight)
    assertEquals(safeTop, topPx.second)
    assertEquals(CallerIdPlacementPreset.TOP, CallerIdPlacementMath.inferPreset(CallerIdPlacement(0.5f, 0.0f)))

    val upperPx = CallerIdPlacementMath.toPixelCoordinates(CallerIdPlacement(0.5f, 0.22f), safeLeft, safeTop, safeRight, safeBottom, cardWidth, cardHeight)
    assertTrue(upperPx.second > topPx.second)
    assertEquals(CallerIdPlacementPreset.UPPER_MIDDLE, CallerIdPlacementMath.inferPreset(CallerIdPlacement(0.5f, 0.22f)))

    val centrePx = CallerIdPlacementMath.toPixelCoordinates(CallerIdPlacement(0.5f, 0.50f), safeLeft, safeTop, safeRight, safeBottom, cardWidth, cardHeight)
    assertEquals(safeTop + (safeBottom - safeTop - cardHeight) / 2, centrePx.second)
    assertEquals(CallerIdPlacementPreset.CENTRE, CallerIdPlacementMath.inferPreset(CallerIdPlacement(0.5f, 0.50f)))

    val lowerPx = CallerIdPlacementMath.toPixelCoordinates(CallerIdPlacement(0.5f, 0.75f), safeLeft, safeTop, safeRight, safeBottom, cardWidth, cardHeight)
    assertTrue(lowerPx.second > centrePx.second)
    assertEquals(CallerIdPlacementPreset.LOWER_MIDDLE, CallerIdPlacementMath.inferPreset(CallerIdPlacement(0.5f, 0.75f)))

    val bottomPx = CallerIdPlacementMath.toPixelCoordinates(CallerIdPlacement(0.5f, 1.0f), safeLeft, safeTop, safeRight, safeBottom, cardWidth, cardHeight)
    assertEquals(safeBottom - cardHeight, bottomPx.second)
    assertEquals(CallerIdPlacementPreset.BOTTOM, CallerIdPlacementMath.inferPreset(CallerIdPlacement(0.5f, 1.0f)))

    val customPlacement = CallerIdPlacement(0.35f, 0.63f)
    assertEquals(CallerIdPlacementPreset.CUSTOM, CallerIdPlacementMath.inferPreset(customPlacement))
    assertEquals("Custom position", CallerIdPlacementMath.formatReadableSummary(customPlacement))

    // 3. Round-trip pixel -> normalized -> pixel stays accurate
    val norm = CallerIdPlacementMath.toNormalized(
      cardLeft = safeLeft + 30,
      cardTop = safeTop + 500,
      safeLeft = safeLeft,
      safeTop = safeTop,
      safeRight = safeRight,
      safeBottom = safeBottom,
      cardWidth = cardWidth,
      cardHeight = cardHeight,
    )
    val backPx = CallerIdPlacementMath.toPixelCoordinates(norm, safeLeft, safeTop, safeRight, safeBottom, cardWidth, cardHeight)
    assertEquals(safeLeft + 30, backPx.first)
    assertEquals(safeTop + 500, backPx.second)

    // 4. Zero / negative movement range (e.g. very tall font-scaled card on compact screen) never clips or divides by zero
    val zeroRangeNorm = CallerIdPlacementMath.toNormalized(
      cardLeft = 100,
      cardTop = 200,
      safeLeft = 40,
      safeTop = 80,
      safeRight = 400,
      safeBottom = 300,
      cardWidth = 500,
      cardHeight = 400,
    )
    assertEquals(0.5f, zeroRangeNorm.normalizedX, 0.001f)
    assertEquals(0.0f, zeroRangeNorm.normalizedY, 0.001f)
    val zeroRangePx = CallerIdPlacementMath.toPixelCoordinates(
      placement = CallerIdPlacement(1.0f, 1.0f),
      safeLeft = 40,
      safeTop = 80,
      safeRight = 400,
      safeBottom = 300,
      cardWidth = 500,
      cardHeight = 400,
    )
    assertEquals(40, zeroRangePx.first)
    assertEquals(80, zeroRangePx.second)

    // 5. Corrupt / NaN / Infinity / out-of-range coordinates safely clamp/fallback
    val corrupt = CallerIdPlacement(Float.NaN, Float.POSITIVE_INFINITY).sanitized()
    assertEquals(0.5f, corrupt.normalizedX, 0.001f)
    assertEquals(CallerIdPlacement.DEFAULT_NORMALIZED_Y, corrupt.normalizedY, 0.001f)

    val outOfBounds = CallerIdPlacement(-5f, 9f).sanitized()
    assertEquals(0f, outOfBounds.normalizedX, 0.001f)
    assertEquals(1f, outOfBounds.normalizedY, 0.001f)

    // 6. Portrait & Landscape independence + Landscape fallback to Portrait when unconfigured
    val portraitOnly = CallerIdPlacementConfig(portrait = CallerIdPlacement(0.5f, 0.5f), landscape = null)
    assertEquals(0.5f, CallerIdPlacementMath.resolveForOrientation(portraitOnly, isLandscape = true)?.normalizedY)

    val bothConfigured = CallerIdPlacementConfig(
      portrait = CallerIdPlacement(0.5f, 0.22f),
      landscape = CallerIdPlacement(0.0f, 0.75f),
    )
    assertEquals(0.22f, CallerIdPlacementMath.resolveForOrientation(bothConfigured, isLandscape = false)?.normalizedY)
    assertEquals(0.75f, CallerIdPlacementMath.resolveForOrientation(bothConfigured, isLandscape = true)?.normalizedY)
    assertEquals(0.0f, CallerIdPlacementMath.resolveForOrientation(bothConfigured, isLandscape = true)?.normalizedX)
  }
}
