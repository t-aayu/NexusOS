# NexusOS v2.1.0 — Android Contacts Export Physical Device Testing Checklist

> **Note**: Do not mark any checkbox as passed without actually executing the test on a physical Android device.
> Do not automatically export your real directory during initial testing — use synthetic contacts or a dedicated test account first.

## 1. Initial Testing

- [ ] **Install update over the existing application**: Install v2.1.0 over v2.0.7 without uninstalling. *Expected*: App opens cleanly with zero crashes.
- [ ] **Verify existing NexusOS data is preserved**: Confirm all existing profiles, photos, notes, groups, tags, and Caller ID settings are intact. *Expected*: Zero data loss.
- [ ] **Verify permission handling**: Open **Settings → Export to Android Contacts** (or long-press a contact → **Save to Android Contacts**) without `WRITE_CONTACTS`. *Expected*: Rationale dialog explains why Contacts permission is needed before requesting it; denying shows settings link and single-contact fallback (`Save via system Contacts app`).
- [ ] **Verify available destination accounts**: Inspect the Account dropdown. *Expected*: Only writable accounts (e.g. Google account, Device/Local if supported) are listed; syncable accounts display a sync notice.
- [ ] **Export one synthetic contact**: Create a synthetic contact with multiple numbers, email, photo, service, batch, cadre, Foundation Course, UPSC rank, and personal notes. Export with default settings. *Expected*: Preview classifies as `New`; export completes with `1 created, 1 photo exported`.
- [ ] **Verify the contact in Android Contacts**: Open the exported contact in the native Contacts app. *Expected*: Display name matches selected format (e.g. `Name (IAS 2026)`).
- [ ] **Verify mobile numbers and email addresses**: Check all numbers, emails, and custom labels. *Expected*: All selected numbers/emails and labels are preserved under a single Android contact.
- [ ] **Verify photograph quality**: Inspect the contact photo in Android Contacts. *Expected*: Crisp, properly oriented photograph without distortion.
- [ ] **Verify professional information**: Check Organisation, Title/Designation, and the `NexusOS` section in Notes. *Expected*: Service, Service Batch, Cadre appear cleanly without blank labels or internal IDs.
- [ ] **Verify private information remains excluded**: Confirm UPSC rank, Foundation Course, personal notes, tags, and introduced-by were NOT exported with default settings. *Expected*: Absent from Android Contacts.
- [ ] **Verify opening the Android contact from NexusOS**: Open the profile in NexusOS and tap **Open in Contacts**. *Expected*: Native Contacts app opens directly to that contact, and the status chip shows `Previously exported`.

## 2. Data Safety

- [ ] **Export an existing Android contact**: Create a synthetic contact in Android Contacts with a customised name (e.g. `Rahul School`), existing photo, and personal note (`School friend`), then export a matching NexusOS profile. *Expected*: Preview detects the match and flags customised name/photo for review rather than silently overwriting.
- [ ] **Preserve customised contact name**: Keep existing Android name during review. *Expected*: Android contact remains `Rahul School`.
- [ ] **Preserve existing photograph**: Keep existing Android photograph. *Expected*: Existing photo is untouched.
- [ ] **Preserve existing notes**: Inspect Notes after export. *Expected*: `School friend` is preserved above the appended `NexusOS` section.
- [ ] **Add a missing secondary number**: Add a second number to the NexusOS profile and re-export. *Expected*: Preview classifies as `Safe update` and appends only the new number while preserving the original primary number.
- [ ] **Resolve a conflicting phone number / field**: Modify a field (e.g. Organisation) in Android Contacts and re-export. *Expected*: Conflict dialog shows side-by-side Android vs NexusOS values with `Keep existing` / `Use NexusOS`.
- [ ] **Export the same contact again**: Immediately re-run export for the same contact. *Expected*: Preview shows `Already saved` / `"All selected contacts are already up to date."` with zero writes.
- [ ] **Verify zero unintended duplicates**: Search Android Contacts for the contact name and phone number. *Expected*: Exactly one Android contact exists.

## 3. Bulk Testing

> Perform initial bulk tests with synthetic contacts or a dedicated test account.

- [ ] **Export 5 contacts**: Multi-select 5 synthetic contacts in People (`Long-press → Select multiple`) and export. *Expected*: All 5 created cleanly.
- [ ] **Export 25 contacts**: Export 25 synthetic contacts. *Expected*: Smooth progress updates and accurate completion counts.
- [ ] **Export 100 contacts**: Export 100 synthetic contacts with photos. *Expected*: Responsive UI, no ANR or Binder transaction failure.
- [ ] **Test filtered export**: Apply Service / Batch / Favourites filter in People or Export screen and export only matching contacts. *Expected*: Only filtered contacts appear in preview and are exported.
- [ ] **Test group creation and membership**: Create a new Android Contact group (e.g. `Test Export Group`) during export. *Expected*: Group is created in the selected account and exported contacts are assigned to it without duplicate memberships.
- [ ] **Test export cancellation**: Start a bulk export and tap **Cancel remaining** mid-way. *Expected*: Export stops cleanly between contacts, reports already-saved contacts honestly, and records partial operation in Export History.
- [ ] **Test interrupted export recovery**: Force-close the app during a bulk export, reopen, and re-run export for the same selection. *Expected*: Already-created contacts are matched as `Already saved` and not duplicated.
- [ ] **Test export history**: Open **Export History** from the Export screen. *Expected*: Timestamp, account, group, and Created/Updated/Skipped/Failed counts match actual runs; clearing history does not delete Android contacts.
- [ ] **Test safe undo**: Tap **Undo eligible new contacts** on a test export, after manually editing one exported contact. *Expected*: Confirmation shows exact counts of eligible vs modified contacts; undo removes only unmodified newly created RawContacts and preserves edited and pre-existing updated contacts.
- [ ] **Test a synthetic roster of 650+ contacts**: Preview and export a 650+ synthetic contact set with photos. *Expected*: Preview builds off the main thread, scrolling stays smooth, and bounded writes complete reliably.
- [ ] **Verify application responsiveness**: Scroll People list, open profiles, and switch tabs after bulk export. *Expected*: Zero jank; Android Contacts status is not queried during list scrolling.

## 4. Final Integration

- [ ] **Verify NexusOS Auto Import suggestions**: Open **People → Auto Import** after exporting. *Expected*: Exported contacts do not reappear as new suggestions; adding a new secondary number to an exported Android contact makes only that new number discoverable.
- [ ] **Verify NexusOS Caller ID**: Simulate or receive a call from an exported contact. *Expected*: Caller ID card continues working normally.
- [ ] **Verify search and filters**: Search by name, phone, service, batch, and cadre in NexusOS. *Expected*: All existing search and filter features work identically.
- [ ] **Verify Android Contacts search**: Search by name, service, batch, or phone in the native Android Contacts app. *Expected*: Exported contacts are immediately searchable.
- [ ] **Verify account synchronisation behaviour where enabled**: If exported to a syncable Google account, check Android account sync status. *Expected*: Android syncs according to system settings without NexusOS modifying sync settings.
- [ ] **Verify existing NexusOS automatic backups**: Open **Settings → Backups** and verify automatic backup schedule and manual `.nxbk` export. *Expected*: Unchanged and compatible.
- [ ] **Verify NexusOS backup restoration**: Restore a `.nxbk` backup and verify existing profiles and photos. *Expected*: Restores cleanly without blindly importing stale Android contact IDs.
- [ ] **Verify light, dark and AMOLED themes**: Check Export Preview, Conflict Dialog, Completion Screen, and Export History in Light, Dark, and AMOLED themes with custom accent colours. *Expected*: Consistent Material 3 contrast and styling.
