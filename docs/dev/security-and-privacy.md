# Security and Privacy: Mabini Colleges Parking System

Version: 1.0 (draft for review)
Owner: College of Computer Studies (system owner). Data protection officer: to be named by the school.

This document describes how the system protects personal data, what the school must do to keep it safe, and what is still open. Keep it up to date when the system or its settings change.

---

## 1. What personal data the system holds

| Data | Who it belongs to | Where it is stored |
|---|---|---|
| Full name, username, School ID, account type, department | Students, faculty, personnel, staff | MySQL database (`users`) |
| Vehicle plate, type, make, model, colour | Vehicle owners | Database (`vehicles`) |
| Registration card PDF and the details read from it (student number, course, year, block, term, class schedule) | Students | Server folder (`uploads`) and database |
| Reservations, visit logs, denied gate attempts | Everyone who parks | Database |
| Warnings, suspensions, penalties | Everyone who parks | Database |
| Profile picture (optional, added by the person) | Anyone who adds one | Server folder `uploads/avatars` (`AVATAR_DIR`); the file name is in `users` |
| Gate camera photos (one per entry, exit and refused attempt) | Vehicle owners, visitors and anyone in the picture | Server folder `uploads/gate-photos` and the visit log |
| Plate numbers read by the gate camera | Vehicle owners and visitors | Used to decide entry; logged as visits |

Passwords are never stored in readable form. Each password is kept as a one-way hash.

---

## 2. Protections already in the system

- **Passwords:** stored as one-way hashes. No API response includes a password or hash.
- **Sign-in:** after 5 wrong passwords the account is locked for 15 minutes. The sign-in error message does not reveal whether a username exists.
- **Sessions:** login tokens expire after 60 minutes. A deactivated account is refused on every request, so a deactivated person cannot keep using an old token.
- **Audit trail:** approving, rejecting, or revoking vehicles, cards and department changes; deactivating or reactivating accounts; resetting passwords; clearing penalties; creating staff accounts; opening a registration card; and viewing a person's record are all recorded with who did them and when. Only the super admin can read the trail (Admin settings > Audit log).
- **Password rule:** at least 10 characters, with letters and numbers, and not one of the most common passwords. Applies to sign-up, password changes and the first super admin account.
- **Access by role:** the server checks the role on every request.
  - Students, faculty, and personnel see only their own records.
  - Parking managers handle the gate, reservation approvals, closed days, penalties, and logs.
  - Only the super admin approves vehicles, registration cards, and department changes, manages people and staff accounts, and opens registration card PDFs.
  - Parking managers and the super admin cannot make parking reservations.
- **Registration cards:** only PDF files are accepted, up to 3 MB. Files are saved under random names. They are not served by the web server, so the only way to open a card is the super admin's download.
- **Gate:** the barrier controller and the gate laptop authenticate with a device key. Without it, they cannot ask whether a vehicle may pass.
- **Profile pictures:** optional. A JPG or PNG up to 2 MB is cut to a centred square, shrunk to 256x256 and saved again as a JPEG, which also removes any location or camera details hidden in the original. Only the owner and the parking staff can see a picture, and the person can remove it any time. Removing or replacing it deletes the file. There is no account deletion in the system yet; when one is added it must delete the picture file too (`AvatarService.delete`).
- **Gate photos:** the super admin can delete a single photo (the trash-bin button on the photo in Gate activity). The deletion is written to the audit trail (GATE_PHOTO_DELETED).
- **Gate photos (storage):** the gate cameras save a picture with each entry, exit and refused attempt. Only the parking manager and super admin can open them, and each opening is written to the audit trail (GATE_PHOTO_VIEWED). They are stored under random names in `uploads/gate-photos` (`SNAPSHOT_DIR`), not served by the web server, and deleted with the visit by the nightly cleanup. Put a notice at the gate that cameras are in use.
- **Automatic deletion:** visit logs, refused gate attempts and their photos are deleted every night at 3 AM Manila time after the retention period (see section 4, item 6).
- **Account changes:** a password change requires the current password. A temporary password from a reset must be changed at the next sign-in.
- **Recorded actions:** gate entries and denied attempts, and penalties (warnings, no-shows, overstays), are kept in the system. Approvals, deactivations, and card views are not recorded yet (see section 4).

---

## 3. Steps taken on the server

- [ ] BitLocker disk encryption turned on for the server drive, with the recovery key stored off the laptop.
- [ ] HTTPS planned with a self-signed certificate for the local network. The gate computer's connection is handled separately, since the gate desk uses plain HTTP.
- [ ] Demo data and demo time turned off for real use (`DEMO_SEED_DATA` and `DEMO_TIME_CONTROL` set to false or removed).
- [ ] Strong, unique values set for `JWT_SECRET`, `DEVICE_API_KEY`, the database password, and the first super admin password. The first super admin password is shown once in the server console when the account is created, so copy it then and change it on first sign-in.
- [ ] `run-server.bat` and `run-gate-desk.bat` kept private, since they contain passwords and keys. They must not be shared, photographed, or stored in Git.
- [ ] Project folder and database backups kept out of Git. The `uploads` and `backups` folders are listed in `.gitignore`.

---

## 4. Known gaps and risks

1. **HTTPS is not on yet.** Until it is set up, passwords and tokens travel unencrypted on the local network (see the HTTPS steps in `docs/dev/DEPLOYMENT.md`).
2. **Data is not encrypted on the disk** until BitLocker or VeraCrypt is turned on for each machine that stores data.
3. **Backups contain all personal data.** The in-app backup (Admin settings > Backup and restore, super admin only) and the nightly copies in the `backups` folder are plain zip files with every table and all photos. They are not encrypted. Keep the `backups` folder on the encrypted drive, out of Git, and keep copies on a locked USB stick. Downloads, restores and the nightly job are recorded (`BACKUP_CREATED`, `BACKUP_RESTORED`); a restore replaces everything, so the audit log afterwards is the one from the backup plus the restore entry.
4. **No second sign-in step yet.** Two-step sign-in (an authenticator app code) is not built. It is the next recommended change for the super admin and parking manager accounts. The password rule does not check passwords against lists of leaked passwords; only a short list of common ones is refused.
5. **The gate computer talks to the server over plain HTTP, and its device key is in `deploy\run-gate-desk.bat`.** Encrypting the connection needs HTTPS on the server and a self-signed certificate. Until then: keep both computers on the school's private Wi-Fi, keep `run-gate-desk.bat` private, give the device key only to the parking staff, and change it if the gate computer is lost.
6. **Retention decisions need the school's approval.** Visit logs and denied gate attempts are deleted after `LOG_RETENTION_DAYS` days (default 30). Registration cards and penalty records are kept until someone deletes them. Suggested values for the school to approve:

   | Record | Default | Allowed range | Counted from |
   |---|---|---|---|
   | Visit logs and refused gate attempts | 365 days | 30 days to 10 years | the visit or attempt |
   | Audit trail | 365 days | 90 days to 10 years | the entry |
   | Rejected registration cards (record, schedule and PDF) | 90 days | 30 days to 10 years | the rejection |
   | Penalty records | 365 days | 30 days to 10 years | the day issued |

   Limits that protect the data: only the super admin can change them. Saving a **shorter** period shows how many records it will delete and asks for confirmation, because the deletion cannot be undone. Every change is written to the audit trail with the old and new value, and those entries are never deleted automatically. A suspension or ban that is still running is not removed when old penalty records are deleted (it lives on the account). Cards that are pending or approved are not deleted by retention. The defaults can also be set before the first start with `LOG_RETENTION_DAYS`, `AUDIT_RETENTION_DAYS`, `REJECTED_CARD_RETENTION_DAYS` and `PENALTY_RETENTION_DAYS` in `run-server.bat`.

7. **Audit trail limits.** It records approvals, rejections, deactivations, password resets, penalty clearing, changes to settings, the nightly cleanup (how many records it deleted), card and person-record views, **failed sign-ins** (the username that was tried and why, never the password) and **sign-ins of staff** accounts. It does not record lists being browsed, successful sign-ins of ordinary users, or plate lookups at the gate, beyond the gate's own log.
8. **Software updates are by hand.** Dependabot (`.github/dependabot.yml`) opens a pull request each week for Java libraries and monthly for GitHub Actions, but the server's Java, MySQL and Windows still need manual updates (see section 5).

## 5. Procedures

**Backups**
- Back up the database regularly, for example with `mysqldump`, and the `uploads` folder with it.
- Encrypt every backup. Keep at least one copy off the server computer.
- Test a restore before relying on a backup.

**Recovery keys and passwords**
- Store BitLocker recovery keys away from the laptop.
- Keep a record of who holds each admin password. Change the super admin password after any staff change.

**Staff accounts**
- Create a staff account only when the person needs it.
- Deactivate accounts of people who leave, the same day they leave.
- Remove access to the server computer for anyone who no longer needs it.

**Device key**
- Change `DEVICE_API_KEY` if the gate laptop or board is lost, given to someone else, or shown to anyone outside the parking staff. Update it in `run-server.bat`, `run-gate-desk.bat`, and the board sketch together.

**Keeping software up to date**
- Each month: check for Dependabot pull requests on GitHub, run `mvn test`, and merge the ones that pass.
- Each month: install Windows updates and restart the server computer in a planned window.
- Each quarter: check that Java 21 and MySQL 8 still receive security updates from their vendors, and upgrade the minor version when one is released.
- Keep a note of each update (date, what changed) in the table in section 7.

**Responding to a problem**
- If a password or the device key may have been exposed, change it right away and check the logs for unusual activity.
- If personal data may have been leaked or lost, the data protection officer decides whether and how to report it. Under the Data Privacy Act of 2012 (RA 10173), breaches must be reported within the time the law requires. Check the current rule with the officer.

**Access to records**
- Students can request copies or corrections of their records through the school's data protection officer.

---

## 6. Privacy law checklist (for the data protection officer)

This is a checklist, not legal advice. The school should confirm each point against RA 10173 and any National Privacy Commission guidance.

- [ ] Students and staff are told what data is collected, why, and how long it is kept.
- [ ] The purpose is limited to parking access, reservations, and the school's safety rules.
- [ ] A retention period is set for each kind of data (logs, cards, penalties, accounts).
- [ ] Who can see each kind of data is written down and matches the roles in section 2.
- [ ] A breach response plan exists and staff know who to call.
- [ ] Whether the school must register its data processing with the National Privacy Commission is confirmed.
- [ ] Any third party that handles the data (hosting, backup providers) has a written agreement.

---

## 7. Review

Review this document when:
- a new feature collects new personal data,
- the system is moved to a new computer or a hosting service,
- a security incident happens,
- and at least once a semester.

| Date | Change | By |
|---|---|---|
|  | First version | |
|  | Added the audit trail, the stricter password rule, configurable log retention, Dependabot, and the update procedure | |
