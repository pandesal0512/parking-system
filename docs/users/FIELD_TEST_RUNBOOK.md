# Field test runbook (deployment week)

(The feature used to be called "pilot mode". On screen it is now **Field test**; inside the code it is still named `pilot`.)

The field test checks that the software and the hardware work together during the deployment week. While it is ON, the gate lets every scan through, registered or not, and records it on the **Field test** page. Reservations, penalties and the normal visit log are not used. There is no end date: the super admin switches it ON and OFF, and the data stays until it is deleted.

**Where things are:** the switch and the "Delete all field test data" button are in **Admin settings > Field test**. The **Field test** page (menu, System) only shows the results. It has no on/off button. Parking managers can open it too, read-only: they see the counts, scans, photos and PDF report, but there is no **Fix** button and they cannot switch the test or delete data.

## Before the week (super admin)
1. Start the server and sign in as the super admin.
2. Check **Admin settings > Gate and devices** shows the gate computer (and the screen board, if used) as **Online**.
3. Make one backup (**Admin settings > Backup and restore > Download backup**) so there is a clean starting point.
4. Tell the testers what is recorded: time, direction, plate or card number, whether the vehicle is registered, and the photo. Only staff can see the photos.

## Starting
1. **Admin settings > Field test**: switch **Field test mode** ON and press **Save changes**.
2. The **Field test** page appears in the menu. Do one test scan and check it shows in the table, with its photo (the **Photo** button opens it in a pop-up; click the picture to enlarge).

## The yellow strip and the offline queue
- While the field test is ON, every staff page (dashboard included) shows a yellow **Field test is ON** strip at the top, and the gate desk window shows a yellow strip with the same words. If you see it and the test is not meant to be running, ask the super admin to switch it off.
- If the server cannot be reached during the field test (cable pulled, server computer restarted), the gate desk **saves every scan** in the `scan-queue` folder next to it and the strip shows how many are waiting. When the server answers again the scans are uploaded automatically, oldest first, with the time they were really read. A scan is never recorded twice.
- **Keep the gate desk running** until the strip no longer shows waiting scans. If you close it, the waiting scans stay in the folder and are sent the next time it runs with the server reachable.
- If the field test was switched off while scans were waiting, those scans are discarded (they are not real gate decisions).
- Outside the field test nothing is queued: the gate desk shows "SERVER NOT REACHABLE: use the manual gate".
- Both computers' clocks should be right: a scan keeps the gate computer's time.
- `scan-queue` holds photos. Do not put it in Git or share it.

## Each day (gate staff)
- [ ] Camera: the plate reads in the gate window (CAMERA mode).
- [ ] RFID reader: a card tapped in RFID mode appears in the table.
- [ ] Screen board: shows the latest result (if used).
- [ ] Server running, and the gate shows Online. The gate desk strip shows no scans waiting.
- [ ] A scan with a misread plate: press **Fix** on its row and type the correct plate. "Registered?" is recalculated and the change is logged.
- [ ] Note any problem in the issues log below.
- [ ] **End of the day: download a backup** and copy it to a USB stick.

## Issues log
| Date and time | What happened | Hardware or software | What was done | Solved? |
|---|---|---|---|---|
|  |  |  |  |  |

## End of the week (super admin)
1. **Admin settings > Field test**: switch it OFF and save. The gate works normally again.
2. Read the **Field test** page for the week and check the counts against the issues log.
3. Press **Download PDF** for the dates of the week (every scan is included, there is no row limit), choose **Save as PDF** in the print window and keep the file with the report. Download a last backup too.
4. **Admin settings > Field test > Delete all field test data**, only after the PDF is saved. A warning shows how many scans and photos will be lost and you must type DELETE. This cannot be undone.
5. Check the **Audit log**: PILOT_STARTED/PILOT_STOPPED (or the setting change), PILOT_SCAN_CORRECTED for each fix, PILOT_DATA_DELETED.

## Hiding it from the screen
The **Field test** page is in the menu while the field test is ON, and afterwards for as long as scans are stored (so the data can still be read and exported). When it is OFF and all data is deleted, the page disappears.

## Known limits
- A card tap has no direction at the gate. The server alternates IN, OUT, IN for each card, so the table shows IN or OUT for cards too.
- "Different plates/cards" counts distinct plate texts and card numbers. A misread plate counts as a different one until it is fixed. A card and a plate of the same vehicle count twice.
- A plate the camera could not read is not recorded: the gate sends a scan only when something is read. Missed reads go in the issues log by hand.
- The scan photo of a card tap is cropped to the IN or OUT camera. If the OUT camera shows "no signal", `CAMERA_OUT` in `run-gate-desk.bat` points at the wrong device (for example OBS's virtual camera): run `py -3.12 tools\gate_desk.py --list-cameras`.
