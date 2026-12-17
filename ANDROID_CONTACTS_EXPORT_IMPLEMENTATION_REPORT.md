# NexusOS v2.1.0 — Android Contacts Export Implementation Report

## 1. Features Implemented

- **Multiple Export Entry Points**:
  - **Individual contact**: `Save to Android Contacts` / `Review Android Contact` / `Update Android Contact` on `PersonDetailScreen` and `Save to Android Contacts` in `PeopleScreen` long-press menu.
  - **Multi-select export**: Long-press `Select multiple` on `PeopleScreen` activates a selection top bar with `All` (visible filtered), `Clear`, and `Export`.
  - **Filtered export**: `Export (N)` inside the `PeopleScreen` Filters sheet, plus rich source filters inside `AndroidContactsExportScreen` (Service, Service Batch, Cadre, Category, Tag, Group, Favourites, Available only in NexusOS, Previously exported with changes).
  - **Entire directory export**: `Settings → Export to Android Contacts`, kept separate from CSV export, vCard sharing, Backup & Restore, Android Contacts Import, and Roster Import.
- **Writable Destination Account Selection**:
  - Dynamically discovers writable accounts via `ContactsContract.RawContacts` and `ContactsContract.Groups` (excluding read-only accounts and without requesting `GET_ACCOUNTS`), revalidates the preferred account on every run, displays a syncable-account notice when applicable, and never silently falls back to another account.
- **Configurable Contact Naming**:
  - 8 naming presets (default `{name} ({service} {batch})`) plus custom template editor with clickable placeholder chips (`{name}`, `{service}`, `{batch}`, `{batch2}`, `{cadre}`, `{designation}`, `{organisation}`, `{category}`), live preview, validation (requires `{name}`, rejects unsupported placeholders), Unicode preservation, empty bracket/separator cleanup, and duplicate service/batch suffix prevention.
- **Independent Field Selection & Privacy Controls**:
  - Default-ON: Contact name (mandatory), mobile numbers, emails, profile photograph, Service, Service batch, Cadre, Designation, Organisation.
  - Default-OFF & never persisted across sessions: Foundation Course, Other Details, UPSC rank, Tags, Category, Personal notes, Introduced by, Posting history.
  - `AndroidNotesFormatter.partitionOtherDetails()` cleanly isolates Foundation Course lines, UPSC rank lines (reusing `RosterImportEngine.parseUpscRankLine`), and general Other Details so enabling Other Details never leaks rank or Foundation Course information.
  - Sensitive-field privacy reminder shown whenever opt-in sensitive fields are enabled.
- **Non-Destructive Notes Management**:
  - Writes professional details under a clean `NexusOS` header without blank labels or internal IDs.
  - Preserves existing Android personal notes, appends/updates only the unmodified `NexusOS` section, and flags manually modified `NexusOS` sections as conflicts for user review.
- **Intelligent Duplicate Matching & Classification**:
  - O(N) lookup indexes across all Android RawContacts with matching priority: (1) previously verified export link, (2) unique normalized phone (reusing `RosterImportEngine.canonicalPhoneVariants` so Indian `+91`/`0`/10-digit formats match while international/Bhutanese numbers are preserved), (3) unique normalized email (`DuplicateMatcher.normalizeEmail`), (4) name similarity as manual review (`AMBIGUOUS`) only — never auto-merged.
  - Classifies into `NEW`, `SAFE_UPDATE`, `ALREADY_SAVED`, `CONFLICT`, `AMBIGUOUS`, `READ_ONLY`, and `INVALID`.
  - Detects cross-account matches, read-only contacts, split phone/email matches, and shared phone numbers within the same export batch.
- **Export Preview, Conflict Resolution & Completion**:
  - Material 3 preview screen with dynamic summary counts, filter chips (`All`, `New`, `Updates`, `Saved`, `Conflicts`, `Skipped`), compact single-row search bar, bulk selection & safe bulk conflict actions (`Conflicts: keep existing & add missing`, `Skip conflicts`), lazy list with thumbnail avatars, and per-contact comparison dialog (side-by-side photos, per-field `Keep existing` / `Use NexusOS`, per-phone/email checkboxes, exact Notes preview, and explicit confirmation for `Create separate`).
  - Completion screen with honest partial/cancelled/completed reporting and actions: `Open Android Contacts`, `View Export History`, `Retry failed contacts`, `Review skipped contacts`, `Undo eligible new contacts`, and `Done`.
- **Android Contact Groups**:
  - Optional assignment to no group, existing destination account group, new group, or existing NexusOS group name; isolated so unsupported group operations warn without failing contact exports.
- **Subtle Export Status Indicator**:
  - Displayed on `PersonDetailScreen` (refreshed lazily on `ON_RESUME` / profile open on `Dispatchers.IO`, never during directory scrolling) with `Open in Contacts` action for verified matches.
- **Local Export History & Safe 7-Day Undo**:
  - Lightweight device-specific history (`SharedPreferencesExportHistoryStore`, latest 50 operations) with `ExportHistoryScreen`.
  - Safe undo verifies 7-day window, `CREATED` outcome, same destination account, unchanged RawContact version and display name, and `linkedRawContactCount <= 1`; preserves modified, linked/aggregated, and pre-existing updated contacts.

## 2. Files Added and Modified

### Added
- `app/src/main/kotlin/com/nexus/prm/data/export/AndroidExportModels.kt`
- `app/src/main/kotlin/com/nexus/prm/data/export/ContactNamingFormatter.kt`
- `app/src/main/kotlin/com/nexus/prm/data/export/AndroidNotesFormatter.kt`
- `app/src/main/kotlin/com/nexus/prm/data/export/AndroidExportEngine.kt`
- `app/src/main/kotlin/com/nexus/prm/data/export/AndroidContactsGateway.kt`
- `app/src/main/kotlin/com/nexus/prm/data/export/AndroidExportHistoryStore.kt`
- `app/src/main/kotlin/com/nexus/prm/data/export/AndroidContactsExporter.kt`
- `app/src/main/kotlin/com/nexus/prm/ui/export/AndroidContactsExportScreen.kt`
- `app/src/main/kotlin/com/nexus/prm/ui/export/ExportHistoryScreen.kt`
- `app/src/test/kotlin/com/nexus/prm/data/export/AndroidContactsExportTest.kt`
- `ANDROID_CONTACTS_EXPORT_PHYSICAL_TESTS.md`
- `ANDROID_CONTACTS_EXPORT_IMPLEMENTATION_REPORT.md`

### Modified
- `app/src/main/AndroidManifest.xml` (added `WRITE_CONTACTS`)
- `app/build.gradle.kts` (`versionCode = 31`, `versionName = "2.1.0"`)
- `app/src/main/kotlin/com/nexus/prm/NexusApp.kt` (wired export gateway, history store, and exporter)
- `app/src/main/kotlin/com/nexus/prm/NavigationKeys.kt` (added `AndroidContactsExportRoute`, `ExportHistoryRoute`)
- `app/src/main/kotlin/com/nexus/prm/Navigation.kt` (wired new routes and callbacks)
- `app/src/main/kotlin/com/nexus/prm/ui/settings/SettingsScreen.kt` (added `Export to Android Contacts`)
- `app/src/main/kotlin/com/nexus/prm/ui/profile/PersonDetailScreen.kt` (added subtle status chip, `Open in Contacts`, and export action)
- `app/src/main/kotlin/com/nexus/prm/ui/people/PeopleScreen.kt` (added long-press `Save to Android Contacts` / `Select multiple`, selection top bar, and `Export (N)` in Filters sheet)
- `README.md` (documented Android Contacts Export)

## 3. Permissions Added

- `android.permission.WRITE_CONTACTS` (requested only when the user initiates an export, preceded by an explicit rationale dialog; single-contact export also offers a permission-free fallback via `ContactsContract.Intents.Insert.ACTION`).
- Reuses existing `android.permission.READ_CONTACTS`.
- **No** `INTERNET`, `GET_ACCOUNTS`, or background-service permissions were added.

## 4. Database and Persistence Changes

- **Zero Room/directory database changes or migrations.** `DirectorySnapshot.CURRENT_SCHEMA_VERSION` (version 3) and `.nxbk` backup format remain completely unchanged.
- Device-specific export history and non-sensitive preferences (`preferredAccount`, `namingPresetName`, `customNamingTemplate`, `preferredGroupByAccountKey`) are stored locally in `nexus_android_export_history_prefs` keyed by a per-installation `deviceInstallationId`.
- Android contact IDs are never written into `.nxbk` backups, and `invalidateForDeviceMigration()` clears stale device-specific links on migration.

## 5. Account Selection Behaviour and Limitations

- Discovers writable accounts from existing non-read-only `RawContacts` and `Groups` without requesting `GET_ACCOUNTS`.
- Offers a `Device (Local)` option when local contacts exist or no other writable account is discovered.
- Limitation: On OEMs that hide empty writable accounts until at least one contact/group exists in that account, only accounts visible via `ContactsContract` are listed; users can still use the native system Contacts insert fallback for single contacts.

## 6. Duplicate Matching, Conflict Resolution & Privacy Protections

- Duplicate matching strictly checks all primary and secondary phone numbers and emails before ever suggesting a name-only match (which is always `AMBIGUOUS` and never auto-merged).
- Customised Android names, existing photos, existing personal notes, and primary phone/email preferences are preserved by default.
- Sensitive fields (`includeUpscRank`, `includePersonalNotes`, `includeIntroducedBy`, `includeOtherDetails`, `includePostingHistory`, `includeTags`, `includeFoundationCourse`, `includeCategory`) always default to `false` and are never persisted across sessions.
- Circular imports are prevented automatically: `AndroidContactImportRules.scanAutoImportCandidates` hides exported contacts whose numbers are all present in NexusOS while still surfacing any newly added secondary phone number.

## 7. Export Recovery and Safe Undo Limitations

- Contacts are written in bounded per-contact `applyBatch()` operations (with downsampled 512px JPEG photo writes in a separate transaction so photo errors never fail a contact write).
- Partial/cancelled exports persist completed records to local history so re-running or retrying reconciles against live Android Contacts state without duplicating already-created contacts.
- Safe Undo is strictly limited to unmodified `CREATED` RawContacts within 7 days with `linkedRawContactCount <= 1`; if Android's sync adapter bumps a RawContact's `VERSION` or aggregates it with another account, Safe Undo conservatively preserves it rather than risking data loss.

## 8. Existing Functionality Reused

- `RosterImportEngine.canonicalPhoneVariants`, `RosterImportEngine.phonesMatch`, `RosterImportEngine.parseUpscRankLine`
- `DuplicateMatcher.normalizeEmail`
- `DirectoryRepository.profiles`, `DirectoryRepository.groups`, `DirectoryRepository.loadPhotoBytes`
- `ProfileAvatar`, `NexusFrostedStyle`, Material 3 theme & navigation architecture
- `AndroidContactImportRules.scanAutoImportCandidates` (circular-import integration)

## 9. Verification Status (Implemented vs Verified)

### Verified via Automated Tests & Build
- `./gradlew.bat testDebugUnitTest`: **100 tests completed, 0 failed** (including all 7 new test suites in `AndroidContactsExportTest.kt` covering Naming, Duplicate Matching, Information Protection, Export/Recovery/Idempotency, Safe Undo/Migration, and Auto Import Integration).
- `./gradlew.bat compileDebugAndroidTestKotlin`: **Passed**.
- `./gradlew.bat assembleDebug`: **Passed** (`app/build/outputs/apk/debug/app-debug.apk`).
- `./gradlew.bat lintDebug`: **Passed (0 errors)**.

### Not Yet Verified (Requires Physical Device Execution)
- All interactive physical-device checks in [ANDROID_CONTACTS_EXPORT_PHYSICAL_TESTS.md](ANDROID_CONTACTS_EXPORT_PHYSICAL_TESTS.md) (real `ContactsProvider` account discovery, OEM local-account behaviour, Google account sync propagation, real photo rendering in Contacts app, and 650+ contact end-to-end throughput).
