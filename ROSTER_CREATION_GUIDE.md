# NexusOS — Roster Creation Guide

This guide explains how to prepare a compatible **NexusOS Roster Import (schema v1)** ZIP or JSON archive completely offline or with an external AI assistant.

> **Where to find these tools in NexusOS**:
> Open **Settings → Optional Features → Roster Import**.
> Roster Import is disabled by default to keep the everyday directory menu minimal. Disabling it only hides the import menu entry and never removes previously imported contacts, photographs, or notes.

---

## Option 1 — Create Using an External AI Assistant

1. Open **Settings → Optional Features → Roster Import → Create using AI**.
2. Optionally enter common defaults (such as Service batch, Foundation Course batch, Examination year, Category, Organisation, or Common tags) and choose whether to include photographs and examination ranks.
   - *Note*: Examination year is kept separate from Service batch and is never guessed automatically.
3. Tap **Copy prompt** (or **Share prompt**) and paste it alongside your source directory document into an AI assistant you trust and are authorised to use.
   - NexusOS itself is 100% offline and never uploads documents or contact information.
4. Download the generated `.zip` archive from your AI assistant and verify it with **Validate roster without importing** before importing.

---

## Option 2 — Create Locally from CSV and Photographs

1. Open **Settings → Optional Features → Roster Import → Download CSV template** to get `NexusOS_Roster_Template.csv`.
2. Fill in your spreadsheet using the supported columns:
   - `name` (required)
   - `phone`, `email`, `tags` (separate multiple values inside a cell using `;` or `|`)
   - `service`, `service_batch`, `cadre`, `fc_batch`, `designation`, `organisation`, `category`, `training_group`, `other_details`
   - `photo_filename` (exact filename inside your photos folder, e.g. `rahul_kumar.jpg`)
   - `upsc_rank` and `examination_year` (when both are present, NexusOS appends `UPSC YYYY Rank N` to `other_details` without duplicating existing identical lines)
3. Open **Create from CSV and photographs**:
   - Select your CSV file.
   - Adjust column mappings if your headers use custom names.
   - Optionally select the folder containing profile photographs (JPEG, JPG, PNG, or WebP). Photographs are matched strictly by exact `photo_filename`, never by sort order.
   - Optionally enter common defaults and review warnings (missing photos, duplicate filenames, unreferenced photos, or rank conflicts).
   - Tap **Save validated ZIP**. NexusOS runs its authoritative parser on the generated archive before declaring success.

---

## Option 3 — Edit the JSON Template Directly

1. Tap **Download JSON template** (or copy it directly) to save `NexusOS_Roster_Template.json`.
2. Follow schema version `1` (see [ROSTER_IMPORT_FORMAT.md](ROSTER_IMPORT_FORMAT.md)):
   - `phones`, `emails`, and `tags` must be JSON arrays of strings.
   - Missing optional fields can be omitted or set to `null`.
   - When packaging a ZIP archive with photos, place `roster.json` directly at the root of the ZIP (not inside an extra parent folder) and place images in `photos/` referenced by exact relative `photo_path`.

---

## Validating and Importing

1. Use **Validate roster without importing** to inspect any ZIP or JSON archive without touching your NexusOS directory.
2. Enable **Roster Import** in **Settings → Optional Features → Roster Import**.
3. Tap **Import ZIP or JSON** (or **People → Import → Import Roster**), review new contacts, safe updates, and conflicts, and confirm.
4. NexusOS automatically creates a pre-import safety backup before applying changes.
5. Once finished, you can disable **Roster Import** again to keep the main import menu clean.

> **Note**: Importing a roster saves contacts into NexusOS only. To copy selected profiles into your phone's native Contacts app, use **Android Contacts Export** separately.
