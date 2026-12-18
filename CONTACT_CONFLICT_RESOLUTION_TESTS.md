# NexusOS — Field-Level Import & Export Conflict Resolution Testing Checklist

> **Note**: Do not mark any checkbox as passed without actually executing the test on a physical Android device.

## 1. Identity Matching

- [ ] **One matching contact**: Import/export a contact matching a single profile. *Expected*: Identified as a single match without ambiguity.
- [ ] **Multiple matching contacts**: Import/export a contact matching two existing profiles. *Expected*: Flagged as ambiguous; never auto-merged; user can pick target, create separate (with confirmation), or skip.
- [ ] **Different names with equivalent mobile numbers**: Match `9876543210` with `+91 98765 43210` where names differ. *Expected*: Name difference shown for review; existing name preserved by default.
- [ ] **Same names with different mobile numbers**: *Expected*: Never auto-merged by name alone; flagged for manual review.
- [ ] **Phone and email matching different profiles**: *Expected*: Flagged as ambiguous identity requiring manual selection.

## 2. Field Selection

- [ ] **Retain existing name**: Keep existing name during conflict review. *Expected*: Existing name unchanged.
- [ ] **Use incoming name**: Select incoming name (or formatted export name for Android export). *Expected*: Saved with incoming/formatted name; original NexusOS profile unchanged during export.
- [ ] **Enter custom name**: Choose Custom and enter a custom name. *Expected*: Saved with the exact custom name.
- [ ] **Select individual mobile numbers**: Uncheck one incoming number. *Expected*: Only checked numbers are saved.
- [ ] **Combine numbers without duplicates**: Equivalent formats appear as a single selectable entry. *Expected*: No duplicate numbers created.
- [ ] **Change primary number**: Switch primary radio button. *Expected*: Chosen number saved as primary.
- [ ] **Preserve custom number labels**: Keep existing custom label (e.g. `Camp Office`). *Expected*: Label preserved.
- [ ] **Combine email addresses**: Merge distinct emails. *Expected*: All selected unique emails retained.
- [ ] **Compare photographs**: Tap side-by-side photos to view larger preview. *Expected*: Clear labels and enlarged preview.
- [ ] **Retain existing photograph**: Keep default existing photo. *Expected*: Existing photo untouched.
- [ ] **Select incoming photograph**: Explicitly choose incoming photo. *Expected*: Destination photo updated.
- [ ] **Resolve conflicting service and cadre**: Choose existing or incoming. *Expected*: Exact selection saved.
- [ ] **Resolve conflicting UPSC ranks**: Choose existing or incoming rank for the same year. *Expected*: Only the rank line is updated; personal notes preserved.
- [ ] **Preserve personal notes**: Confirm personal notes remain intact on import and excluded by default on Android Contacts export. *Expected*: Zero data loss or accidental export.
- [ ] **Verify final preview matches saved information**: Compare Final Merged Preview against saved profile. *Expected*: Exact match.

## 3. Bulk Operations

- [ ] **Apply one conflict rule across multiple contacts**: Tap `Use NexusOS names` or `Conflicts: keep existing & add missing`. *Expected*: Applied across eligible conflicts; ambiguous identities remain excluded.
- [ ] **Override a bulk rule for an individual contact**: Tap one contact after applying a bulk rule and change its choice. *Expected*: Individual override preserved.
- [ ] **Navigate between unresolved conflicts**: Use **Prev / Next** inside the conflict dialog. *Expected*: Steps cleanly between conflicts without returning to the main list.
- [ ] **Cancel without modifying contacts**: Cancel before confirming. *Expected*: Zero changes saved.
- [ ] **Repeat import without duplication**: Re-run import immediately. *Expected*: Reports up to date / zero duplicates.
- [ ] **Repeat export without duplication**: Re-run export immediately. *Expected*: Reports already saved / zero duplicates.

## 4. Integration and Regression

- [ ] **Android Contacts import**: Works cleanly with existing multi-select and editor.
- [ ] **Android Contacts export**: Works cleanly with custom name, formatted name, and Prev/Next conflict nav.
- [ ] **Auto Import**: Works cleanly and ignores already-known numbers.
- [ ] **CSV import**: Works cleanly.
- [ ] **vCard import**: Works cleanly.
- [ ] **ZIP roster import**: Works cleanly with custom name and conflict resolution.
- [ ] **Backup merge restoration**: Works cleanly without losing existing data.
- [ ] **Optional Features visibility remains respected**: Disabled optional features remain hidden.
- [ ] **Caller ID continues working**: Saved placement and matching unaffected.
- [ ] **Existing photographs and relationships remain intact**: Zero regressions.
