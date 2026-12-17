# NexusOS v2.2.0 — Physical Device Testing Checklist

> **Device Record** (fill in during physical testing):
> - Device model: ___________________________
> - Android version: ________________________
> - Navigation mode (Gesture / 3-button): ___
> - OEM-specific notes: _____________________
>
> **Note**: Do not mark any checkbox as passed without actually executing the test on a physical Android device.

## 1. Existing Application Upgrade

- [ ] **Create a manual backup before updating**: Export a `.nxbk` backup from Settings → Backups. *Expected*: Backup succeeds.
- [ ] **Install the update over the existing application**: Install v2.2.0 over the previous version. *Expected*: App starts cleanly with zero crashes.
- [ ] **Verify that the existing contact count is unchanged**: Check People header count. *Expected*: Identical to before upgrade.
- [ ] **Verify imported officer profiles**: Open several previously imported profiles. *Expected*: All fields intact.
- [ ] **Verify existing photographs**: Inspect profile photos. *Expected*: All photos render normally.
- [ ] **Verify UPSC ranks**: Inspect Other Details on ranked profiles. *Expected*: All rank lines preserved.
- [ ] **Verify personal notes and relationships**: Check Where we met, Other details, postings, and introductions. *Expected*: Preserved unchanged.
- [ ] **Verify existing preferences**: Check theme, accent colour, default country, and backup settings. *Expected*: Preserved.
- [ ] **Verify Caller ID remains enabled where previously configured**: Open Settings → Caller ID. *Expected*: Role and toggle state preserved.

## 2. Optional Features

- [ ] **Open Settings → Optional Features**: Verify screen opens cleanly. *Expected*: Shows `0 of 5 enabled` on first open.
- [ ] **Verify all five feature entries**: Confirm Roster Import, CSV Directory Creator, Android Contacts Bulk Export, Advanced Data Management, and Developer Diagnostics are listed. *Expected*: All 5 present and disabled by default.
- [ ] **Verify advanced functionality is hidden by default**: Check People → Import, long-press menu, and Settings. *Expected*: Roster Import, multi-select bulk export, and diagnostics are hidden; individual Save to Android Contacts, CSV import, vCard, Auto Import, and Backups remain visible.
- [ ] **Enable each feature independently**: Toggle each switch ON one by one. *Expected*: Corresponding menus/tools appear immediately without restarting.
- [ ] **Verify corresponding menus appear immediately**: Check People → Import (Roster Import), People long-press (Select multiple), Settings (Export to Android Contacts), and Optional Features config screens. *Expected*: All immediately accessible.
- [ ] **Disable each feature independently**: Toggle each switch OFF. *Expected*: Corresponding menus disappear immediately.
- [ ] **Verify existing data remains unchanged**: Confirm directory count, photos, ranks, and export history remain untouched. *Expected*: Zero data loss.
- [ ] **Test Disable all**: Enable multiple features and tap **Disable all**. *Expected*: Confirmation dialog appears; confirming resets all 5 to disabled without affecting core features or data.
- [ ] **Restart the application**: Force-stop and reopen NexusOS. *Expected*: Optional feature choices persist.
- [ ] **Verify regular backup and restore remain accessible**: Open Settings → Backups with all optional features disabled. *Expected*: Full backup & restore functionality remains available.

## 3. Caller ID Placement Editor

- [ ] **Open Settings → Caller ID → Card Placement**: Tap **Adjust placement**. *Expected*: Full-screen editor opens without requesting extra permissions.
- [ ] **Verify the sample card resembles the production card**: Compare typography, margins, frosted surface, and tags. *Expected*: Identical to production card with fictional `Rahul Kumar` sample.
- [ ] **Drag the card to the top**: Drag smoothly to the top edge. *Expected*: Stops cleanly below status bar / cutout.
- [ ] **Drag the card to the centre**: Drag to centre. *Expected*: Subtle alignment guides and haptic cue appear.
- [ ] **Drag the card to the bottom**: Drag to bottom edge. *Expected*: Floating control panel moves to top so bottom edge is reachable; card stays above navigation bar.
- [ ] **Test horizontal movement where available**: Test on wide/landscape screen. *Expected*: Smooth horizontal movement within margins.
- [ ] **Verify screen boundaries**: Try dragging off all 4 edges. *Expected*: Card never becomes inaccessible or clipped.
- [ ] **Test every placement preset**: Tap Top, Upper middle, Centre, Lower middle, Bottom. *Expected*: Card jumps smoothly to each preset.
- [ ] **Save a custom position**: Drag to a custom Y position and tap **Save**. *Expected*: Shows `"Caller ID position saved"` and Caller ID settings summary updates.
- [ ] **Reopen the editor**: Tap **Adjust placement** again. *Expected*: Card opens at the saved custom position.
- [ ] **Cancel an unsaved change**: Drag to a new spot and tap **Cancel** / Back → **Discard**. *Expected*: Previously saved position is preserved.
- [ ] **Test reset to default**: Tap **Reset** in editor (verify preview resets without saving until Save is tapped) and **Reset to default** in Caller ID settings. *Expected*: Restores default position.
- [ ] **Rotate the phone**: Rotate to landscape inside editor. *Expected*: Unsaved portrait changes are preserved while landscape placement is configured independently.
- [ ] **Configure independent landscape placement**: Save a distinct landscape placement and rotate back. *Expected*: Both orientations remember their own positions.
- [ ] **Test increased system font size**: Increase Android system font scale and reopen editor. *Expected*: Taller card remains fully inside usable bounds.
- [ ] **Test system light and dark modes**: Toggle Android system Dark theme. *Expected*: Sample card follows system light/dark mode independently of NexusOS app theme.
- [ ] **Test Caller ID simulation**: Tap **Test Caller ID** in Caller ID Settings. *Expected*: Full-screen simulation displays fictional card at saved position and auto-closes after 10 seconds (and optional 10s live overlay works when overlay permission is granted).

## 4. Actual Incoming Calls

- [ ] **Receive a call with the screen unlocked**: *Expected*: Caller ID card appears at the saved position.
- [ ] **Receive a call with the screen locked**: *Expected*: Card appears at saved position within lock-screen safe bounds.
- [ ] **Receive a call while using another application**: *Expected*: Card appears at saved position over the active app.
- [ ] **Receive a call with NexusOS closed**: *Expected*: Card loads saved placement promptly without delaying ringing.
- [ ] **Receive a call after device restart**: *Expected*: Saved placement survives reboot.
- [ ] **Verify Answer and Decline controls remain accessible**: *Expected*: Phone controls remain unobstructed.
- [ ] **Temporarily drag the card during a call**: Drag to another spot while ringing. *Expected*: Card moves smoothly for the current call.
- [ ] **Verify the next call returns to the saved position**: Place another call. *Expected*: Card returns to saved default (live drag did not overwrite saved position).
- [ ] **Verify card dismissal**: Tap dismiss (`✕`). *Expected*: Card disappears immediately.
- [ ] **Verify card removal after answering**: Answer the call. *Expected*: Card is removed cleanly.
- [ ] **Verify card removal after declining**: Decline the call. *Expected*: Card is removed cleanly.
- [ ] **Verify tapping a locked-screen card requires authentication**: Tap card on lock screen. *Expected*: Prompts device unlock before opening profile.
- [ ] **Verify a long contact name remains visible**: *Expected*: No clipping off-screen.
- [ ] **Verify a contact with multiple tags**: *Expected*: Tag overflow chip (`+N`) fits cleanly.
- [ ] **Verify a contact without professional details**: *Expected*: Clean compact card without blank lines.
