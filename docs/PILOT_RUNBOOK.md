# Pilot test runbook (deployment week)

The pilot test checks that the software and the hardware work together during the deployment week. While the pilot is ON, the gate lets every scan through, registered or not, and records it on the **Pilot test** page. Reservations, penalties and the normal visit log are not used. There is no end date: the admin turns the pilot ON and OFF, and the data stays until it is deleted.

## Before the week (super admin)
1. Start the server and sign in as the super admin.
2. Check **Gate and devices** shows the gate computer (and the screen board, if used) as **Online**.
3. Open **Pilot test**. Confirm the banner says the pilot is OFF.
4. Tell the testers what is recorded: time, direction, plate or card number, whether the vehicle is registered, and the photo. Only staff can see the photos.

## Starting the pilot
1. On **Pilot test**, press **Turn pilot ON**. The banner shows that the pilot is on.
2. Check the gate shows its normal screen and the first scan appears on the **Pilot test** table.

## Each day (gate staff)
- [ ] Camera: the plate reads on the gate window (camera mode).
- [ ] RFID reader: a card tapped in RFID mode appears on the table.
- [ ] Screen board: shows the latest result (if used).
- [ ] Server running, and the gate shows Online on **Gate and devices**.
- [ ] Note any problem in the issues log below.

## Issues log
| Date and time | What happened | Hardware or software | What was done | Solved? |
|---|---|---|---|---|
|  |  |  |  |  |

## End of the week (super admin)
1. Press **Turn pilot OFF** when the week is over (or at any time to stop letting scans through).
2. Read the **Pilot test** dashboard for the week and check the counts against the issues log.
3. Press **Download CSV** and keep the file with the report.
4. Press **Delete all pilot data** only after the CSV is saved. A warning shows how many scans and photos will be lost, and you must type DELETE to confirm. This cannot be undone.
5. Check the **Audit log** shows PILOT_STARTED, PILOT_STOPPED and PILOT_DATA_DELETED.

## Hiding it from the screen
The Pilot test page is in the menu while the pilot is ON, or while **Show the Pilot test page** is switched on in Admin settings (Pilot test section). With the pilot OFF and that switch OFF, the page is not shown at all. The data stays in the database.

## Known limits
- Entries and exits count only scans where the direction was set. An RFID card has no direction on the gate, so its scans show as "Card (automatic)". They are counted in the totals but not as entries or exits.
- "Different vehicles" counts distinct plates and card numbers read.
- A plate the camera could not read is not recorded: the gate sends a scan only when a plate or card is read. Missed reads need to go in the issues log by hand.
- Owner names are not shown on the pilot page yet.
