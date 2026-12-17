# NexusOS v2.2.0 — Implementation & Verification Report

## 1. Features Implemented

### Part A — Optional Features (`Settings → Optional Features`)
- Centralised five independently toggleable optional features in `OptionalFeaturePreferences.kt` (all **disabled by default** on both fresh installs and upgrades without a saved preference; no new database tables):
  1. **Roster Import**: ZIP/JSON roster import, validation, AI prompt generator, JSON template, sample ZIP, built-in guide, and post-import optional disable prompt.
  2. **CSV Directory Creator**: Offline CSV-to-ZIP roster builder with column auto-detection & mapping, exact `photo_filename` matching, rank generation, and automatic post-build parser validation (independent of Roster Import; offers explicit enable button if Roster Import is off).
  3. **Android Contacts Bulk Export**: Multi-select, filtered, and full-directory Android Contacts export with custom naming, groups, conflict resolution, local export history, and safe 7-day undo.
  4. **Advanced Data Management**: Directory statistics, duplicate/missing-mobile/missing-photo/incomplete-details audit views, verified unreferenced photo review, and safe bulk editing (preserves populated values by default; explicit opt-in required to overwrite).
  5. **Developer Diagnostics**: Read-only technical diagnostics across Application, Directory, Backup, Caller ID, and Permissions with strictly sanitised Copy and TXT export (zero PII, zero destructive actions).
- Added a compact `X of 5 enabled` summary and a confirmed **Disable all** action on `OptionalFeaturesScreen`.

### Part B — Caller ID Placement Editor (`Settings → Caller ID → Card Placement`)
- Added `CallerIdPlacement.kt` (`CallerIdPlacementMath`, `CallerIdPlacementPreferences`) storing normalised coordinates (`0.0..1.0`) independently for **Portrait** and **Landscape** in `nexus_caller_id_prefs`.
- Added `CallerIdPlacementEditorScreen` (full-screen interactive drag-and-drop editor rendering the actual production `R.layout.view_caller_id_card` view via `CallerIdOverlayManager.bindCallerIdCardView` with fictional sample data and system light/dark mode).
- Features: vertical presets (Top, Upper middle, Centre, Lower middle, Bottom, Custom), horizontal alignment when space permits, subtle alignment guides and haptic cues, accessible fine nudge controls, collapsible floating panel that auto-moves opposite the card and hides during drags, Clean Preview mode, Reset (preview-only until Save), and unsaved-changes Back confirmation dialog.
- Added `CallerIdTestSimulationScreen` (**Test Caller ID**): 10-second auto-closing in-app simulation at the saved position plus optional 10-second live overlay preview when overlay permission is granted.
- Updated `CallerIdOverlayManager` to measure actual card height and apply the saved orientation placement during incoming calls while keeping live dragging temporary-only (never overwriting the saved default).

## 2. Optional Feature Visibility Rules & Preserved Core Functionality

- Disabling any optional feature immediately removes its menu entries and guards stale routes with an explanation and **Open Settings** button, without restarting the app and without ever deleting previously created contacts, photos, ranks, or export history.
- **Always preserved regardless of toggles**: Contact creation/editing/deletion, search, filters, categories, tags, groups, favourites, Manual/Automatic Backup & Restore, individual *Save to Android Contacts* / *Update Android Contact*, existing Export History & Safe Undo access (via feature config screen), Android Contacts Import, Auto Import, regular CSV import/export, vCard import/sharing, and Caller ID.

## 3. Preference Storage & Database Changes

- **Zero database schema changes or migrations** (`DirectorySnapshot.CURRENT_SCHEMA_VERSION = 3` unchanged; `.nxbk` backups fully compatible).
- **Preferences added**:
  - `nexus_optional_features_prefs`: 5 boolean keys (default `false`).
  - `nexus_caller_id_prefs`: portrait/landscape normalised X/Y floats + `isSet` flags + sanitised `caller_id_last_presentation_result` string.
- **Permissions**: No new permissions added in v2.2.0 (`INTERNET` remains absent; Placement Editor requires zero extra permissions).

## 4. Caller ID Placement Calculations, Orientation & Lock-Screen Behaviour

- Normalised coordinates (`0f..1f`) are calculated over the usable movement range (`availableWidth = (safeRight - safeLeft - cardWidth).coerceAtLeast(0)`, `availableHeight = (safeBottom - safeTop - cardHeight).coerceAtLeast(0)`).
- On display, `CallerIdOverlayManager` reads `WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()`, measures actual card height (`View.MeasureSpec.UNSPECIFIED`), and clamps `(actualX, actualY)` strictly within safe bounds so tall names, tags, or increased font scales never clip off-screen.
- Landscape uses its own saved placement when configured, or safely derives from the Portrait normalised coordinates when unconfigured.
- Lock-screen incoming calls use the saved placement within lock-screen safe insets while preserving `FLAG_SHOW_WHEN_LOCKED` and device-unlock authentication via `CallerIdUnlockActivity` on tap.

## 5. Verification Status

### Verified via Automated Tests & Build
- `.\gradlew.bat testDebugUnitTest`: **Passed** (107 tests completed, 0 failed — including `V220OptionalFeaturesAndCallerIdPlacementTest`, `OptionalRosterAndUtilitiesTest`, `AndroidContactsExportTest`, and all existing suites).
- `.\gradlew.bat lintDebug`: **Passed (0 errors)**.
- `.\gradlew.bat compileDebugAndroidTestKotlin`: **Passed**.
- `.\gradlew.bat assembleDebug`: **Passed** (`app/build/outputs/apk/debug/app-debug.apk`).

### Known Limitations & Remaining Physical-Device Verification
- OEM-specific lock-screen overlay restrictions or gesture-bar inset quirks may adjust overlay placement to the nearest system-permitted position.
- All physical-device tests in [NEXUSOS_V2_2_0_PHYSICAL_TESTS.md](NEXUSOS_V2_2_0_PHYSICAL_TESTS.md) (real incoming calls, lock-screen authentication, device rotation, OEM navigation bars, and font scaling) require manual execution on a physical Android device and are intentionally left unchecked.
