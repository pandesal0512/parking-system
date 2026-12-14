# Backup and restore (Admin settings > Backup and restore)

Super admin only. The page is in Admin settings, in the "Backup and restore" card.

* **Download backup**: makes one zip with everything (every database table, plus gate photos, registration cards and profile pictures) and downloads it. Do this at the end of each day of the field test, and copy the zip to a USB stick or another computer.
* **Restore from a backup file**: choose a zip. A pop-up shows what the file holds next to what the system holds now (accounts, vehicles, visit records, field test scans...) and says what will be lost. It REPLACES everything and never merges. Type RESTORE to confirm.
* **Automatic copies**: every night at 3:30 the server saves a backup in the `backups/` folder (the last 7 are kept). They are listed on the same card and can be downloaded from there.
* **Safety copy**: before every restore the current data is saved as `before-restore-<date>.zip` in `backups/`. If a restore was a mistake, restore that file.

## How it stays safe
* A restore is all-or-nothing: if anything fails, the database is left as it was.
* The file is checked first. A file that is not a backup of this system, is damaged, or comes from a different database version is refused and nothing changes.
* It never merges with current data, so ids cannot clash. Everything is replaced together.
* After a restore everyone must sign in again.

## Notes
* Backups hold personal data (names, plates, photos). Keep them private. Add `backups/` to `.gitignore`.
* Settings (optional, in application.properties): `app.backup.dir` (default `backups`), `app.backup.nightly` (default true), `app.backup.cron` (default `0 30 3 * * *`).
* Works with MySQL and H2. It needs no MySQL command line tools.

## Field test PDF report and corrections
* Field test page > **Download PDF** makes a report (summary and every scan in the chosen dates, no 2000-row limit). The print window opens: choose **Save as PDF** as the printer and press Save. Tick *include photos* to add small pictures (first 300 scans). The report is grouped by day, then Morning (AM) and Afternoon/evening (PM), each with its own counts.
* **Fix** on a row corrects a misread plate or card number. "Registered?" is worked out again and the change is written to the audit log (PILOT_SCAN_CORRECTED).
