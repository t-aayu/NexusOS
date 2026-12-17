# Changelog

## v2.2.0 (versionCode 32)
- **Optional Features (`Settings → Optional Features`)**:
  - Centralised 5 independently configurable optional features (all disabled by default on fresh installs and upgrades; disabling never deletes data):
    1. **Roster Import** (ZIP/JSON roster import, validation, AI prompt, JSON template, sample ZIP, built-in guide, post-import optional disable prompt)
    2. **CSV Directory Creator** (offline CSV-to-ZIP roster builder with column mapping, exact `photo_filename` matching, and automatic post-build validation)
    3. **Android Contacts Bulk Export** (multi-select, filtered, and full-directory export with custom naming, groups, conflict resolution, local history, and safe 7-day undo; individual *Save to Android Contacts* always remains available)
    4. **Advanced Data Management** (directory statistics, duplicate/incomplete/missing-photo audit views, verified unreferenced photo review, and safe bulk editing with explicit overwrite opt-in)
    5. **Developer Diagnostics** (read-only technical diagnostics across App, Directory, Backup, Caller ID, and Permissions with strictly sanitised copy/TXT export containing zero personal data)
- **Caller ID Placement Editor (`Settings → Caller ID → Card Placement`)**:
  - Full-screen interactive drag-and-drop placement editor using the actual production Caller ID card layout and system light/dark styling.
  - Vertical presets (Top, Upper middle, Centre, Lower middle, Bottom, Custom), horizontal alignment where space permits, accessible fine nudge controls, clean preview mode, and independent Portrait & Landscape normalised coordinate persistence.
  - **Test Caller ID** 10-second in-app simulation (plus optional 10-second live overlay when overlay permission is granted).
  - Incoming calls use the saved placement while retaining temporary live dragging without overwriting the saved default.

## v2.1.0 (versionCode 31)
- Added selective **Android Contacts Export** with writable account selection, 8 naming presets + custom placeholders, privacy-first field selection, `NexusOS`-managed Android Notes, duplicate matching & conflict resolution, Android Contact Groups, profile status indicator, local export history, and safe 7-day undo.

## v2.0.7
- Roster import UPSC rank compatibility, exact line-level Other Details deduplication, and rank conflict resolution.

## v2.0.6
- Offline ZIP/JSON Roster Import with profile photographs, intelligent duplicate matching, conflict resolution, and pre-import safety backups.
