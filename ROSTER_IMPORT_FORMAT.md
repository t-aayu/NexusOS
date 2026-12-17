# NexusOS Roster Import Format Specification

NexusOS supports offline roster imports from either:
- A **ZIP archive** (`.zip`) containing `roster.json` and optional photographs, or
- A standalone **`roster.json`** file for imports without photographs.

## 1. ZIP Archive Layout

```text
YourRoster.zip
├── roster.json          # Required
├── photos/              # Optional directory of profile photos
│   ├── 0001.jpeg
│   ├── 0002.png
│   └── ...
└── missing_photos.txt   # Optional informational file (ignored by importer)
```

- Unrelated files inside the archive are ignored safely.
- Archive paths must be relative (no leading `/` or `\`, no drive letters, no `..` traversal, and no duplicate case-insensitive entry names).
- Encrypted/password-protected ZIP archives are rejected with an error message.

## 2. Resource Limits

| Limit | Maximum |
|---|---|
| Archive size | 100 MB |
| Total expanded size | 300 MB |
| Contacts per roster | 5,000 |
| `roster.json` size | 20 MB |
| Individual photograph size | 10 MB |
| Supported photo formats | `.jpg`, `.jpeg`, `.png`, `.webp` |

## 3. JSON Schema (`version: 1`)

```json
{
  "version": 1,
  "contacts": [
    {
      "name": "Example Officer",
      "phones": ["9000000001"],
      "emails": ["example@gov.in"],
      "service": "IAS",
      "service_batch": "2026",
      "fc_batch": "101st Foundation Course",
      "training_group": "Group A",
      "cadre": "AGMUT",
      "designation": "Officer Trainee",
      "organisation": "LBSNAA",
      "category": "Fellow Officer",
      "tags": ["101st FC"],
      "photo_path": "photos/0001.jpeg",
      "other_details": "Optional note",
      "source_page": 1,
      "source_row": 1
    }
  ]
}
```

### Field Mapping

| JSON field | Required | NexusOS target | Notes |
|---|---|---|---|
| `version` | Yes | Schema version | Must be `1`. |
| `contacts` | Yes | Contact array | Up to 5,000 items. |
| `name` | Yes | Contact name | Original spelling & capitalisation preserved. |
| `phones` | No | Mobile numbers | Multiple numbers supported. Indian variants (`+91`, `0`, 10-digit) match automatically; international & Bhutanese numbers are preserved intact. |
| `emails` | No | Email addresses | Multiple emails supported. |
| `service` | No | Service | Original abbreviation preserved. |
| `service_batch` | No | Service batch | Kept distinct from `fc_batch`. |
| `fc_batch` | No | Other details | Stored as `Foundation Course batch: <value>` without duplicating existing lines. |
| `training_group` | No | Other details | Stored as `Training group: <value>` without duplicating existing lines. |
| `cadre` | No | Cadre | |
| `designation` | No | Designation | |
| `organisation` | No | Organisation | |
| `category` | No | People category | Matches built-in or custom category. |
| `tags` | No | Tags | Combined without case-insensitive duplicates. |
| `photo_path` | No | Profile photo | Exact relative path inside the ZIP (or `null`). Never matched by filename order or row index. |
| `other_details` | No | Other details | Appended line-by-line without duplicating existing text. |
| `source_page`, `source_row` | No | Informational only | Optional document trace fields; never required. |

Unknown optional JSON fields are ignored gracefully.

## 4. Merge & Safety Guarantees

- Roster import **always merges** and never offers full-directory replacement.
- Existing personal notes (`whereWeMet`, `otherDetails`), posting history, introductions, favourites, internal IDs, creation dates, labels, primary number preferences, and existing profile photos are preserved by default.
- Before committing any changes, NexusOS creates and verifies an encrypted pre-import safety backup in `filesDir/safety_backups/` (separate from daily automatic backup retention).
- Re-importing the same archive is idempotent (`Your directory is already up to date.`).

## 5. Optional Feature Toggle & Creation Utilities

- Roster Import is managed under **Settings → Optional Features → Roster Import** and is **disabled by default** to keep the everyday import menu clean. Disabling it never removes previously imported contacts, photos, or ranks.
- The same screen provides built-in offline utilities sharing this exact schema version `1`:
  - Downloadable JSON template (`NexusOS_Roster_Template.json`), CSV template (`NexusOS_Roster_Template.csv`), and synthetic sample ZIP (`NexusOS_Sample_Roster.zip`).
  - Offline AI extraction prompt generator (**Create using AI**).
  - Offline **Create from CSV and photographs** ZIP builder.
  - Standalone **Validate roster without importing** checker.
- See [ROSTER_CREATION_GUIDE.md](ROSTER_CREATION_GUIDE.md) for step-by-step instructions.
