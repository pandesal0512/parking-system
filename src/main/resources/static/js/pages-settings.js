/*
 * Super admin: Admin settings, everything in one page.
 * A list of sections on the left, one card per section on the right, and a bar at the bottom that appears
 * when something has changed. Capacity numbers and the switches below are saved together with "Save changes".
 *   GET/PUT /api/admin/settings       the numbers and switches (reservations, penalties, gate, cards)
 *   GET/PUT /api/admin/capacity/...   spaces per area and vehicle type
 *   GET /api/manager/dashboard        how many vehicles are inside, and which gate boards are online
 * Staff accounts and the Audit log are the existing pages, shown inside their own cards.
 */
(function () {
    'use strict';

    const { el, notice, badge, loading, label, table } = UI;
    const Pages = (window.Pages = window.Pages || {});

    const GROUP_NAME = { capacity: 'Parking capacity', reservations: 'Reservations', penalties: 'Penalties', gate: 'Gate and devices', cards: 'Registration cards', retention: 'Data retention' };

    /** What each setting is called on the page. */
    const SETTING_TEXT = {
        'reservation.max-hours': ['Longest reservation', 'How long one reservation can last.', 'hours'],
        'reservation.max-days-ahead': ['Book up to', 'How many days ahead a reservation can be made.', 'days'],
        'reservation.max-per-day': ['Reservations per day', 'How many open reservations one person can hold in a day.', ''],
        'reservation.closed-on-sundays': ['Closed on Sundays', 'No reservations on Sundays.'],
        'reservation.block-holidays': ['Block holidays', 'No reservations on the days marked in Closed days.'],
        'cards.auto-reserve-default': ['Reserve class days automatically', 'Whether new students start with automatic reservation on, once their registration card is approved. Each student can change their own.'],
        'penalty.no-show-ban-threshold': ['Reservation ban after', 'How many no-shows before a user can no longer reserve.', 'no-shows'],
        'penalty.overstay-suspension-days': ['Overstay suspension', 'Days a user cannot reserve or enter after an overstay.', 'days'],
        'pilot.on': ['Field test mode', 'ON: the gate accepts every scan, registered or not, with no reservation, and records it on the Field test page. OFF: the gate works normally. Recorded data is kept until you delete it below.'],
        'cards.required': ['Students must upload a card', 'A student has to upload the registration card before registering a vehicle.'],
        'cards.max-mb': ['Largest file', 'PDF files only.', 'MB'],
        'gate.rfid-cooldown-minutes': ['RFID card cooldown', 'After a card is used for an entry or exit, the same card is ignored for this long. This stops a double tap.', 'minutes'],
        'retention.logs-days': ['Visit logs and refused attempts', 'Finished visits, refused gate attempts and their gate photos.', 'days'],
        'retention.audit-days': ['Audit trail', 'Who did what. Changes to these retention periods are always kept.', 'days'],
        'retention.rejected-cards-days': ['Rejected registration cards', 'Counted from the day the card was rejected. The PDF is deleted too.', 'days'],
        'retention.penalties-days': ['Penalty records', 'Counted from the day the penalty was issued. A suspension or ban that is still running is not affected.', 'days']
    };

    Pages.adminSettings = function (me, root) {
        root.append(el('h1', {}, 'Admin settings'));
        root.append(el('p', { class: 'soft intro' }, 'Everything that controls how the parking system behaves, in one place.'));

        const state = {
            defs: [],          // from the server: key, group, kind, min, max, value, defaultValue, changed
            saved: {},         // key -> value as saved
            values: {},        // key -> value as shown (may be edited)
            capacity: [],      // [{area, vehicleType, capacity}] as saved
            capValues: {},     // 'AREA/TYPE' -> number as shown
            dashboard: null
        };

        const content = el('div', { class: 'settings-content' }, loading());
        const nav = el('nav', { class: 'settings-nav', 'aria-label': 'Settings sections' });
        const search = el('input', { type: 'search', class: 'settings-search', placeholder: 'Search settings…', 'aria-label': 'Search settings' });
        const layout = el('div', { class: 'settings-layout' }, el('div', { class: 'settings-side' }, search, nav), content);
        root.append(layout);

        const sections = [];   // {id, title, node, navLink}
        const bar = el('div', { class: 'save-bar', hidden: true, role: 'region', 'aria-label': 'Unsaved changes' });
        const barText = el('span', { class: 'save-text', role: 'status' });
        const barError = el('span', { class: 'save-error', role: 'alert' });
        const discardButton = el('button', { type: 'button', class: 'btn small' }, 'Discard');
        const saveButton = el('button', { type: 'button', class: 'btn small primary' }, 'Save changes');
        bar.append(el('div', { class: 'save-info' }, barText, barError), discardButton, saveButton);

        /* ---------- what changed ---------- */

        function changedKeys() {
            return Object.keys(state.values).filter((k) => state.values[k] !== state.saved[k]);
        }
        function changedCapacity() {
            return state.capacity.filter((c) => state.capValues[c.area + '/' + c.vehicleType] !== c.capacity);
        }
        function refreshBar() {
            const settings = changedKeys();
            const capacity = changedCapacity();
            const total = settings.length + capacity.length;
            bar.hidden = total === 0;
            barError.textContent = '';
            if (total === 0) return;
            const names = new Set(settings.map((k) => GROUP_NAME[state.defs.find((d) => d.key === k).group]));
            if (capacity.length) names.add(GROUP_NAME.capacity);
            barText.replaceChildren(el('b', {}, total + (total === 1 ? ' unsaved change' : ' unsaved changes')), ' · ' + [...names].join(', '));
        }

        /* ---------- controls ---------- */

        function numberControl(initial, min, max, unit, onChange, ariaLabel) {
            const input = el('input', { type: 'number', min, max, step: 1, value: initial, class: 'stepper-input', 'aria-label': ariaLabel });
            function set(value) {
                let n = Number(value);
                if (!Number.isFinite(n)) n = initial;
                n = Math.min(max, Math.max(min, Math.round(n)));
                input.value = n;
                onChange(n);
            }
            const minus = el('button', { type: 'button', class: 'stepper-btn', 'aria-label': 'Decrease ' + ariaLabel }, '−');
            const plus = el('button', { type: 'button', class: 'stepper-btn', 'aria-label': 'Increase ' + ariaLabel }, '+');
            minus.addEventListener('click', () => set(Number(input.value) - 1));
            plus.addEventListener('click', () => set(Number(input.value) + 1));
            input.addEventListener('change', () => set(input.value));
            return {
                node: el('div', { class: 'stepper' }, minus, input, unit ? el('span', { class: 'stepper-unit' }, unit) : null, plus),
                reset: (v) => { input.value = v; }
            };
        }

        function switchControl(on, onChange, ariaLabel) {
            const b = el('button', { type: 'button', role: 'switch', class: 'toggle-switch', 'aria-checked': String(on), 'aria-label': ariaLabel });
            b.addEventListener('click', () => {
                const next = b.getAttribute('aria-checked') !== 'true';
                b.setAttribute('aria-checked', String(next));
                onChange(next);
            });
            return { node: b, reset: (v) => b.setAttribute('aria-checked', String(v)) };
        }

        function segmentedControl(options, current, onChange, ariaLabel) {
            const group = el('div', { class: 'segmented', role: 'radiogroup', 'aria-label': ariaLabel });
            const buttons = options.map((o) => {
                const b = el('button', { type: 'button', role: 'radio', 'aria-checked': String(o.value === current) }, o.label);
                b.addEventListener('click', () => { setValue(o.value); onChange(o.value); });
                group.append(b);
                return { b, o };
            });
            function setValue(v) { buttons.forEach(({ b, o }) => b.setAttribute('aria-checked', String(o.value === v))); }
            return { node: group, reset: setValue };
        }

        /** The controls on screen, so Discard can put the saved values back without rebuilding the page. */
        const resets = [];

        function row(title, text, control) {
            return el('div', { class: 'setting-row' }, el('div', { class: 'setting-text' }, el('b', {}, title), el('span', {}, text)), control);
        }

        function settingRow(key) {
            const def = state.defs.find((d) => d.key === key);
            if (!def) return null;
            const [title, text, unit] = SETTING_TEXT[key];
            let control;
            if (def.kind === 'SWITCH') {
                control = switchControl(state.values[key] === 'true', (v) => { state.values[key] = String(v); refreshBar(); }, title);
            } else {
                control = numberControl(Number(state.values[key]), def.min, def.max, unit,
                    (n) => { state.values[key] = String(n); refreshBar(); }, title);
            }
            resets.push(() => control.reset(def.kind !== 'SWITCH' ? state.values[key] : state.values[key] === 'true'));
            return row(title, text, control.node);
        }

        /* ---------- sections ---------- */

        function card(id, title, text, ...body) {
            return el('section', { class: 'settings-card', id: 'settings-' + id, 'aria-labelledby': 'settings-' + id + '-title' },
                el('header', {}, el('div', {}, el('h2', { id: 'settings-' + id + '-title' }, title), el('p', {}, text))),
                ...body);
        }

        function capacitySection() {
            const usage = {};
            ((state.dashboard && state.dashboard.types) || []).forEach((t) => { usage[t.area + '/' + t.vehicleType] = t.inside; });
            const parts = [];
            ['GENERAL', 'FACULTY'].forEach((area) => {
                parts.push(el('h3', { class: 'settings-subhead' }, label('area', area)));
                const grid = el('div', { class: 'capacity-grid' });
                state.capacity.filter((c) => c.area === area).forEach((c) => {
                    const id = c.area + '/' + c.vehicleType;
                    const bar = el('i', {});
                    const track = el('div', { class: 'usage-track' }, bar);
                    const note = el('small', {});
                    function paint() {
                        const cap = state.capValues[id];
                        const inside = usage[id] || 0;
                        const pct = cap > 0 ? Math.min(100, Math.round(inside * 100 / cap)) : 0;
                        bar.style.width = pct + '%';
                        track.className = 'usage-track' + (pct >= 100 ? ' full' : pct >= 80 ? ' busy' : '');
                        note.textContent = cap === 0 && area === 'FACULTY' ? 'Sent to the general lot' : inside + ' of ' + cap + ' spaces in use';
                    }
                    const control = numberControl(state.capValues[id], 0, 1000, '', (n) => { state.capValues[id] = n; paint(); refreshBar(); },
                        label('area', area) + ' ' + label('vehicleType', c.vehicleType) + ' spaces');
                    resets.push(() => { control.reset(state.capValues[id]); paint(); });
                    paint();
                    grid.append(el('div', { class: 'capacity-item' }, el('h4', {}, label('vehicleType', c.vehicleType)), control.node, track, note));
                });
                parts.push(grid);
            });
            return card('capacity', 'Parking capacity',
                'How many vehicles each part of the lot can hold. Changing a number affects new reservations only. '
                + 'Faculty and personnel use the faculty parking when it has spaces for their type; set a faculty number to 0 to send that type to the general lot.',
                ...parts);
        }

        // A switch value may come back as true/false, 1/0 or text; this reads it either way.
        function isOn(v) { return v === true || v === 1 || v === '1' || v === 'true'; }

        function pilotSection() {
            const count = el('span', { class: 'soft' }, 'Checking the recorded field test data...');
            const wipe = el('button', { type: 'button', class: 'btn small danger' }, 'Delete all field test data');
            const message = el('div');
            function showCount(n) {
                count.textContent = n === 0 ? 'There is no recorded field test data.' : n + ' field test scan(s) and their photos are stored.';
                wipe.disabled = n === 0;
            }
            Api.get('/api/pilot/status').then((s) => showCount(s.scans)).catch((err) => { count.textContent = err.message; wipe.disabled = true; });
            // Deleting is permanent, so the admin must type DELETE after reading what will be lost.
            wipe.addEventListener('click', async () => {
                message.replaceChildren();
                let status;
                try {
                    status = await Api.get('/api/pilot/status');
                } catch (err) {
                    message.replaceChildren(notice(err.message, 'error'));
                    return;
                }
                const typed = window.prompt('WARNING: this permanently deletes ' + status.scans + ' field test scan(s) and all their '
                    + 'photos. It cannot be undone. Download the CSV on the Field test page first if you need the records.\n\nType DELETE to confirm:');
                if (typed !== 'DELETE') return;
                try {
                    await Api.del('/api/pilot/scans');
                    showCount(0);
                    if (window.setPilotData) window.setPilotData(false);
                    message.replaceChildren(notice('All field test data was deleted.', 'success'));
                } catch (err) {
                    message.replaceChildren(notice(err.message, 'error'));
                }
            });
            return card('pilot', 'Field test', 'For the deployment week. Switch it on to start, off to stop. Changes apply when you save.',
                settingRow('pilot.on'),
                el('div', { class: 'pilot-delete' }, el('p', {}, count), wipe, message));
        }

        function backupSection() {
            const message = el('div');
            const saved = el('div', { class: 'backup-saved' });
            const download = el('button', { type: 'button', class: 'btn small' }, 'Download backup');
            const restore = el('button', { type: 'button', class: 'btn small danger' }, 'Restore from a backup file...');
            const picker = el('input', { type: 'file', accept: '.zip,application/zip', 'aria-label': 'Backup file' });
            picker.hidden = true;

            const kb = (bytes) => bytes >= 1048576 ? (bytes / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(bytes / 1024)) + ' KB';

            async function showSaved() {
                try {
                    const list = await Api.get('/api/admin/backup');
                    if (list.length === 0) {
                        saved.replaceChildren(el('p', { class: 'soft' }, 'No backup is saved on the server yet.'));
                        return;
                    }
                    saved.replaceChildren(el('p', { class: 'soft' }, 'Saved on the server (a copy is made every night at 3:30, the last 7 are kept):'),
                        ...list.slice(0, 8).map((b) => {
                            const get = el('button', { type: 'button', class: 'btn small quiet' }, 'Download');
                            get.addEventListener('click', () => Api.download('/api/admin/backup/files/' + b.name, b.name)
                                .catch((err) => message.replaceChildren(notice(err.message, 'error'))));
                            const kind = b.name.startsWith('before-restore') ? ' (made automatically before a restore)' : '';
                            return el('p', {}, new Date(b.created).toLocaleString() + ' - ' + kb(b.bytes) + kind + ' ', get);
                        }));
                } catch (err) {
                    saved.replaceChildren(notice(err.message, 'error'));
                }
            }

            download.addEventListener('click', async () => {
                message.replaceChildren();
                download.disabled = true;
                try {
                    await Api.download('/api/admin/backup/download', 'parking-backup.zip');
                    message.replaceChildren(notice('Backup downloaded. Keep it somewhere safe, it holds personal data.', 'success'));
                    showSaved();
                } catch (err) {
                    message.replaceChildren(notice(err.message, 'error'));
                } finally {
                    download.disabled = false;
                }
            });

            restore.addEventListener('click', () => { message.replaceChildren(); picker.value = ''; picker.click(); });
            const NAMES = [['users', 'Accounts'], ['vehicles', 'Vehicles'], ['reservations', 'Reservations'],
                ['access_logs', 'Visit records'], ['denied_attempts', 'Denied attempts'], ['pilot_scans', 'Field test scans'],
                ['audit_log', 'Audit log entries']];
            const post = (path, file) => fetch(path, {
                method: 'POST',
                headers: { Authorization: 'Bearer ' + Api.getToken(), 'Content-Type': 'application/zip' },
                body: file
            });
            async function failure(response) {
                const data = await response.json().catch(() => null);
                return new Error((data && data.message) || 'The request failed (' + response.status + '). Nothing was changed.');
            }

            /* The pop-up: what the file holds, what the system holds now, and a typed confirmation. */
            function confirmRestore(file, info) {
                return new Promise((resolve) => {
                    const cancel = el('button', { type: 'button', class: 'btn' }, 'Cancel');
                    const go = el('button', { type: 'button', class: 'btn danger' }, 'Replace everything with this backup');
                    const typed = el('input', { type: 'text', placeholder: 'RESTORE', 'aria-label': 'Type RESTORE to confirm', autocomplete: 'off' });
                    go.disabled = true;
                    const body = [el('h2', {}, info.ok ? 'Restore this backup?' : 'This file cannot be restored')];
                    if (!info.ok) {
                        body.push(el('p', {}, info.problem));
                    } else {
                        body.push(
                            el('p', {}, el('b', {}, file.name), ' was made on ' + new Date(info.created).toLocaleString() + '.'),
                            el('p', {}, el('b', {}, 'This REPLACES everything now in the system. Nothing is merged: '),
                                'the current data is deleted and the data in the backup takes its place. Anything created after the backup was made will be gone.'),
                            table(['Data', 'In the backup', 'In the system now'],
                                NAMES.filter(([k]) => k in info.backup || k in info.current).map(([k, name]) => {
                                    const was = info.backup[k] || 0;
                                    const now = info.current[k] || 0;
                                    return [name, String(was), now > was ? now + '  (' + (now - was) + ' will be lost)' : String(now)];
                                }), ''),
                            el('p', { class: 'soft' }, 'A safety copy of the current data is saved first. All photos are replaced too.'),
                            el('label', {}, 'Type RESTORE to confirm ', typed));
                    }
                    const box = el('dialog', { class: 'notes-dialog', 'aria-label': 'Restore a backup' }, ...body,
                        el('div', { class: 'notes-actions' }, cancel, ...(info.ok ? [go] : [])));
                    const finish = (value) => { box.close(); box.remove(); resolve(value); };
                    typed.addEventListener('input', () => { go.disabled = typed.value.trim() !== 'RESTORE'; });
                    cancel.addEventListener('click', () => finish(false));
                    go.addEventListener('click', () => finish(true));
                    box.addEventListener('cancel', () => { box.remove(); resolve(false); });
                    document.body.append(box);
                    box.showModal();
                });
            }

            picker.addEventListener('change', async () => {
                const file = picker.files && picker.files[0];
                if (!file) return;
                message.replaceChildren(notice('Reading the backup file...', 'info'));
                restore.disabled = true;
                download.disabled = true;
                try {
                    const look = await post('/api/admin/backup/inspect', file);
                    if (!look.ok) throw await failure(look);
                    const info = await look.json();
                    message.replaceChildren();
                    if (!(await confirmRestore(file, info)) || !info.ok) {
                        restore.disabled = false;
                        download.disabled = false;
                        return;
                    }
                    message.replaceChildren(notice('Restoring... do not close this page.', 'info'));
                    const response = await post('/api/admin/backup/restore?confirm=RESTORE', file);
                    if (!response.ok) throw await failure(response);
                    message.replaceChildren(notice('Restore finished. The page reloads in a moment, then sign in again.', 'success'));
                    Api.clearToken();
                    setTimeout(() => window.location.reload(), 3000);
                } catch (err) {
                    message.replaceChildren(notice(err.message, 'error'));
                    restore.disabled = false;
                    download.disabled = false;
                }
            });

            showSaved();
            return card('backup', 'Backup and restore',
                'One file with everything: accounts, vehicles, reservations, logs, settings, field test scans and all photos. Download one at the end of each day.',
                el('div', { class: 'pilot-delete' }, el('div', { class: 'row-actions' }, download, restore), picker, message, saved));
        }

        function gateSection() {
            const devices = (state.dashboard && state.dashboard.devices) || [];
            const rows = devices.length === 0
                ? [el('p', { class: 'soft settings-empty' }, 'No gate device has connected since the server started.')]
                : devices.map((d) => row(d.deviceId, 'Last heard ' + d.secondsAgo + (d.secondsAgo === 1 ? ' second ago' : ' seconds ago'),
                    badge(d.online ? 'Online' : 'Offline', d.online ? 'good' : 'bad')));
            return card('gate', 'Gate and devices', 'Gate computers and cameras that have reported in. The gate reads the plate first; the RFID card is the backup and decides in or out by itself.',
                settingRow('gate.rfid-cooldown-minutes'), ...rows);
        }

        /** Staff accounts and the audit log are existing pages, shown inside a card. */
        function embedded(id, title, text, render) {
            const holder = el('div', { class: 'settings-embed' });
            render(me, holder);
            const heading = holder.querySelector(':scope > h1');
            if (heading) heading.remove();
            holder.querySelectorAll(':scope > p.intro').forEach((p) => p.remove());
            return card(id, title, text, holder);
        }

        function build() {
            sections.length = 0;
            resets.length = 0;
            const list = [
                { id: 'capacity', title: 'Parking capacity', node: capacitySection() },
                { id: 'reservations', title: 'Reservations', node: card('reservations', 'Reservations', 'Booking rules for students, faculty and personnel.',
                    ...['reservation.max-hours', 'reservation.max-days-ahead', 'reservation.max-per-day', 'cards.auto-reserve-default',
                        'reservation.closed-on-sundays', 'reservation.block-holidays'].map(settingRow)) },
                { id: 'penalties', title: 'Penalties', node: card('penalties', 'Penalties', 'What happens when someone does not show up or stays too long.',
                    ...['penalty.no-show-ban-threshold', 'penalty.overstay-suspension-days'].map(settingRow)) },
                { id: 'gate', title: 'Gate and devices', node: gateSection() },
                { id: 'pilot', title: 'Field test', node: pilotSection() },
                { id: 'cards', title: 'Registration cards', node: card('cards', 'Registration cards', 'The registration card a student uploads with their vehicle.',
                    ...['cards.required', 'cards.max-mb'].map(settingRow)) },
                { id: 'retention', title: 'Data retention', node: card('retention', 'Data retention', 'How long records are kept. Records older than this are deleted every night at 3:00. Shortening a period deletes the older records for good, so you will be asked to confirm.',
                    ...['retention.logs-days', 'retention.audit-days', 'retention.rejected-cards-days', 'retention.penalties-days'].map(settingRow)) },
                { id: 'backup', title: 'Backup and restore', node: backupSection() },
                { id: 'staff', title: 'Staff accounts', node: embedded('staff', 'Staff accounts', 'Parking managers and the people who sign in to run the gate.', Pages.staffAccounts) },
            ];
            list.forEach((s) => sections.push(s));
            nav.replaceChildren(...sections.map((s) => {
                const link = el('a', { href: '#settings-' + s.id, class: 'settings-nav-link' }, s.title);
                link.addEventListener('click', (event) => {
                    event.preventDefault();
                    s.node.scrollIntoView({ behavior: 'smooth', block: 'start' });
                });
                s.navLink = link;
                return link;
            }));
            content.replaceChildren(...sections.map((s) => s.node), bar);
            filter();
            watchScroll();
        }

        function filter() {
            const q = search.value.trim().toLowerCase();
            sections.forEach((s) => {
                const show = !q || s.node.textContent.toLowerCase().includes(q) || s.title.toLowerCase().includes(q);
                s.node.hidden = !show;
                s.navLink.hidden = !show;
            });
        }
        search.addEventListener('input', filter);

        let observer = null;
        function watchScroll() {
            if (observer) observer.disconnect();
            if (!('IntersectionObserver' in window)) return;
            observer = new IntersectionObserver((entries) => {
                entries.filter((e) => e.isIntersecting).forEach((e) => {
                    sections.forEach((s) => s.navLink.classList.toggle('on', s.node === e.target));
                });
            }, { rootMargin: '-10% 0px -70% 0px' });
            sections.forEach((s) => observer.observe(s.node));
            if (sections[0]) sections[0].navLink.classList.add('on');
        }

        /* ---------- loading and saving ---------- */

        async function load() {
            const [defs, capacity, dashboard] = await Promise.all([
                Api.get('/api/admin/settings'),
                Api.get('/api/capacity'),
                Api.get('/api/manager/dashboard').catch(() => null)
            ]);
            state.defs = defs;
            state.saved = {};
            defs.forEach((d) => { state.saved[d.key] = d.value; });
            state.values = Object.assign({}, state.saved);
            state.capacity = capacity;
            state.capValues = {};
            capacity.forEach((c) => { state.capValues[c.area + '/' + c.vehicleType] = c.capacity; });
            state.dashboard = dashboard;
            build();
            refreshBar();
        }

        discardButton.addEventListener('click', () => {
            state.values = Object.assign({}, state.saved);
            state.capacity.forEach((c) => { state.capValues[c.area + '/' + c.vehicleType] = c.capacity; });
            resets.forEach((r) => r());
            refreshBar();
        });

        saveButton.addEventListener('click', () => UI.busy(saveButton, async () => {
            barError.textContent = '';
            try {
                const values = {};
                changedKeys().forEach((k) => { values[k] = state.values[k]; });
                // A shorter retention period deletes records. Say how many, and ask first.
                const shorter = {};
                Object.keys(values).forEach((k) => {
                    if (k.startsWith('retention.') && Number(values[k]) < Number(state.saved[k])) shorter[k] = values[k];
                });
                if (Object.keys(shorter).length) {
                    const n = await Api.post('/api/admin/settings/retention-preview', { values: shorter });
                    if (n.visits + n.refused + n.audit + n.rejectedCards + n.penalties > 0) {
                        const parts = [[n.visits, 'visits'], [n.refused, 'refused attempts'], [n.audit, 'audit entries'],
                            [n.rejectedCards, 'rejected cards'], [n.penalties, 'penalty records']]
                            .filter((x) => x[0] > 0).map((x) => x[0] + ' ' + x[1]);
                        const ok = window.confirm('Saving will delete ' + parts.join(', ') + ' the next time the cleanup runs (tonight at 3:00). This cannot be undone.\n\nSave anyway?');
                        if (!ok) return;
                    }
                }
                if (Object.keys(values).length) await Api.put('/api/admin/settings', { values });
                if ('pilot.on' in values && window.setPilotOn) window.setPilotOn(isOn(values['pilot.on']));
                for (const c of changedCapacity()) {
                    await Api.put('/api/admin/capacity/' + c.area + '/' + c.vehicleType, { capacity: state.capValues[c.area + '/' + c.vehicleType] });
                }
                await load();
                barText.textContent = '';
                bar.hidden = false;
                barText.append(el('b', {}, 'Saved.'));
                setTimeout(() => { if (changedKeys().length + changedCapacity().length === 0) bar.hidden = true; }, 2500);
            } catch (err) {
                barError.textContent = err.message;
            }
        }));

        load().catch((err) => content.replaceChildren(notice(err.message, 'error')));

        return () => { if (observer) observer.disconnect(); };
    };
})();
