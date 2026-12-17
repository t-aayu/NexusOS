# NexusOS — Optional Roster Import & Creation Utilities Physical Device Testing Checklist

> **Note**: Do not mark any checkbox as passed without actually executing the test on a physical Android device.
> Do not automatically reimport the real 652-officer directory during testing — use synthetic test records or the generated sample ZIP.

## 1. Upgrade & Data Safety

- [ ] **Install update over the existing application**: Install over the existing NexusOS installation without uninstalling. *Expected*: App starts cleanly with zero crashes.
- [ ] **Verify existing directory count is unchanged**: Open People and check total profile count. *Expected*: Identical to before upgrade.
- [ ] **Verify existing officer photographs**: Open several previously imported profiles with photographs. *Expected*: All photographs load identically.
- [ ] **Verify previously imported UPSC rank information**: Open profiles with UPSC rank in Other Details. *Expected*: Rank lines and personal notes remain untouched.

## 2. Default Hidden State & Toggle Behaviour

- [ ] **Verify Roster Import is hidden by default**: Tap **Import** on the People screen. *Expected*: `Import from Android Contacts`, `Import vCard`, and `Import CSV` are shown; `Import Roster` is hidden.
- [ ] **Verify regular CSV import remains visible**: Confirm `Import CSV` still opens the standard CSV import screen. *Expected*: Works identically to before.
- [ ] **Enable Roster Import from Settings**: Go to **Settings → Optional Features → Roster Import** and toggle **Enable Roster Import** ON. *Expected*: Setting persists immediately.
- [ ] **Verify the import option appears**: Return to People and tap **Import**. *Expected*: `Import Roster` now appears in the import sheet.

## 3. Templates, Sample ZIP & AI Prompt

- [ ] **Download JSON template**: In **Settings → Optional Features → Roster Import**, tap **Download JSON template** and save `NexusOS_Roster_Template.json`. *Expected*: Valid UTF-8 schema v1 JSON saved via SAF.
- [ ] **Download CSV template**: Tap **Download CSV template** and save `NexusOS_Roster_Template.csv`. *Expected*: Valid CSV with all 16 documented columns saved via SAF.
- [ ] **Download sample ZIP**: Tap **Download sample ZIP** and save `NexusOS_Sample_Roster.zip`. *Expected*: Valid ZIP containing `roster.json` (5 fictional contacts) and `photos/` (3 synthetic images).
- [ ] **Generate and copy an AI prompt**: Open **Create using AI**, enter optional defaults (e.g. Service batch, Exam year), toggle photographs/rank, tap **Preview prompt**, **Copy prompt**, and **Share prompt**. *Expected*: Prompt reflects only entered preferences, omits disabled sections, displays privacy reminder, and never attaches personal files.

## 4. Validation & Offline CSV-to-Roster Creation

- [ ] **Validate the sample ZIP**: Open **Validate roster without importing** and select `NexusOS_Sample_Roster.zip`. *Expected*: Reports schema v1, 5 valid contacts, 3 available photographs, 1 UPSC rank entry, 0 errors, and makes no directory changes.
- [ ] **Generate ZIP from synthetic CSV data**: Open **Create from CSV and photographs**, select a synthetic CSV and a folder of sample photos, review column mapping & warnings, and save the validated ZIP. *Expected*: Archive is validated before save completes; missing/unreferenced photos are reported cleanly.
- [ ] **Verify generated photograph associations**: Validate or preview the generated ZIP and check that each photo maps to the exact `photo_filename` row. *Expected*: No photo shifting when rows have missing photos.
- [ ] **Preview the generated roster**: Open **Import Roster** and preview the generated ZIP. *Expected*: Shows accurate counts, photos, and details.
- [ ] **Cancel import and verify no changes**: Tap **Cancel** on the preview screen. *Expected*: Directory count and existing profiles are unchanged.

## 5. Disable, Persistence & Regression

- [ ] **Disable Roster Import again**: Toggle **Enable Roster Import** OFF in **Settings → Optional Features → Roster Import** (or via the post-import card). *Expected*: `Import Roster` disappears from the main Import menu.
- [ ] **Restart the application**: Force-stop and relaunch NexusOS. *Expected*: Roster Import remains disabled.
- [ ] **Verify existing data remains intact**: Confirm all contacts, photos, groups, tags, and ranks remain unchanged. *Expected*: Zero data loss.
- [ ] **Verify backup and restore continue working**: Open **Settings → Backups** and verify manual `.nxbk` backup creation and restore picker. *Expected*: Works cleanly without interference from the Optional Features toggle.
