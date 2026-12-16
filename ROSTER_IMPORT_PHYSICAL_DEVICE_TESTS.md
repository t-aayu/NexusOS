# NexusOS — Roster Import Physical Device Verification Checklist

Execute these checks on a physical Android device before signing off a production import of a real roster archive. Do not mark any item as passed unless it has actually been verified on the device.

## Supplied Roster Verification (`NexusOS_101st_FC.zip`)

- [ ] Select `NexusOS_101st_FC.zip` from **People → Import → Import Roster**.
  - *Expected:* SAF file picker opens without requesting broad storage permissions; progress indicator displays `"Reading roster..."` and `"Checking 652 contacts..."`.
- [ ] Confirm that **652** contact records are detected in the summary card.
- [ ] Confirm that **638** photographs are reported as **Photos available**.
- [ ] Confirm that **14** contacts without photographs are reported as **Photos unavailable** and do not block import.
- [ ] Confirm that `service_batch` is mapped to **2026** (distinct from Foundation Course batch).
- [ ] Confirm that Foundation Course information (`101st Foundation Course`) is preserved in **Other details** (`Foundation Course batch: 101st Foundation Course`).
- [ ] Confirm that Bhutanese phone numbers (e.g. `+975...` or 8-digit numbers) are preserved without adding `+91` or discarding the contacts.
- [ ] Spot-check several photograph-to-contact associations in the preview list.
  - *Expected:* Each contact shows the exact photograph referenced by its `photo_path`.
- [ ] Verify contacts immediately before and after contacts with missing photographs.
  - *Expected:* Missing photos display initials and never shift photographs onto subsequent contacts.
- [ ] Scroll rapidly through all 652 contacts and test search (Name, Phone, Service, Cadre) and filter chips (`All`, `New`, `Updates`, `Conflicts`, `Unchanged`, `Invalid`, and `Service`).
  - *Expected:* Smooth scrolling with lazy thumbnail loading and no memory crashes.

## Existing Directory Verification

- [ ] Create a manual encrypted backup (**Settings → Backups**) before testing.
- [ ] Verify existing contacts, personal notes, tags, groups, and photos before import.
- [ ] Import a small subset of selected new contacts and verify they appear in **People**.
- [ ] Merge an existing contact with missing fields (e.g. missing `service`, `service_batch`, or `photo`) and verify enrichment succeeds without creating a duplicate.
- [ ] Verify preservation of existing personal notes, pinned notes, tags, groups, introductions, posting history, primary phone preference, and existing profile photo.
- [ ] Resolve at least one conflicting field (e.g. different `service` or `name`) using the side-by-side comparison dialog (**Keep existing** vs **Use imported**).
- [ ] Start an import, make selections, then tap **Cancel**.
  - *Expected:* No changes are written to the NexusOS directory.
- [ ] Import the complete approved roster and note the safety backup path displayed on the completion screen.
- [ ] Tap **View imported contacts** on the completion screen.
  - *Expected:* People opens with a temporary **Imported (N)** filter chip without creating permanent unwanted tags.
- [ ] Force-close and restart NexusOS.
  - *Expected:* All imported contacts and photographs remain available.
- [ ] Import the exact same ZIP archive a second time.
  - *Expected:* Summary displays `"Your directory is already up to date."`, no duplicate profiles/numbers/tags/notes are created, and no unnecessary write or safety backup is performed.
- [ ] Verify **Nexus Caller ID** triggers and displays the expected name/service/batch for an imported contact on an incoming call.
- [ ] Verify **Search** and **Service** / **Category** / **Group** filters include the newly imported contacts.
- [ ] Create a new encrypted `.nxbk` backup and restore it on a clean installation (or test device) to confirm all imported photographs survive backup and restore.
