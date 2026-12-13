/* The Pilot test page (super admin): its own dashboard and its own scans, separate from the real Dashboard. */
(function () {
    'use strict';

    const { el, notice, table } = UI;
    const Pages = (window.Pages = window.Pages || {});
    const MAX_PHOTOS = 300;
    const pad = (n) => String(n).padStart(2, '0');
    const isoDay = (d) => d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());

    Pages.pilot = function (me, root) {
        root.append(el('h1', {}, 'Field test'));
        root.append(el('p', { class: 'soft intro' },
            'For the deployment week. While the field test is ON, the gate accepts every scan, registered or not, and records it here. '
            + 'Reservations, penalties and the normal visit log are not used. Switch the field test on or off, or delete its data, in Admin settings > Field test.'));

        const banner = el('p', { class: 'pilot-state' });
        const stats = el('div', { class: 'pilot-stats' });
        const filters = el('div', { class: 'pilot-filters' });
        const list = el('div');
        root.append(banner, stats, filters, list);

        const today = isoDay(new Date());
        const from = el('input', { type: 'date', value: today, 'aria-label': 'From' });
        const to = el('input', { type: 'date', value: today, 'aria-label': 'To' });
        const show = el('button', { type: 'button', class: 'btn small' }, 'Show');
        const pdf = el('button', { type: 'button', class: 'btn small quiet' }, 'Download PDF');
        const withPhotos = el('input', { type: 'checkbox' });
        filters.append(el('label', {}, 'From ', from), el('label', {}, 'To ', to), show, pdf,
            el('label', { class: 'pilot-photos' }, withPhotos, ' include photos (first ' + MAX_PHOTOS + ')'));
        root.append(el('p', { class: 'soft' }, 'Download PDF opens the print window: choose "Save as PDF" as the printer and press Save.'));

        let scans = [];

        function stat(label, value) {
            return el('div', { class: 'pilot-stat' }, el('b', {}, String(value)), el('span', {}, label));
        }

        function drawBanner(status) {
            banner.textContent = status.on
                ? 'Field test is ON. Every scan is let through and recorded.'
                : 'Field test is OFF. The gate works normally. The recorded data below is kept until it is deleted in Admin settings.';
        }

        async function load() {
            const range = '?from=' + from.value + '&to=' + to.value;
            try {
                const [sum, rows] = await Promise.all([
                    Api.get('/api/pilot/summary' + range),
                    Api.get('/api/pilot/scans' + range)
                ]);
                scans = rows;
                stats.replaceChildren(
                    stat('Scans', sum.scans), stat('Entries', sum.entries), stat('Exits', sum.exits),
                    stat('Registered', sum.registered), stat('Not registered', sum.notRegistered),
                    stat('By camera (plate)', sum.byCamera), stat('By RFID card', sum.byRfid),
                    stat('Different plates/cards', sum.differentVehicles));
                list.replaceChildren(table(['When', 'Direction', 'Read by', 'Plate or card', 'Registered?', 'Photo', ''],
                    rows.map((r) => [
                        new Date(r.when).toLocaleString(),
                        r.direction === 'AUTO' ? 'Card (automatic)' : r.direction,
                        r.readBy === 'RFID' ? 'RFID card' : 'Camera',
                        r.identifier,
                        r.registered ? 'Registered' : 'Not registered',
                        r.photo
                            ? el('button', { type: 'button', class: 'btn small quiet', onclick: () => window.GatePhoto.open('Scan photo', r.photo) }, 'Photo')
                            : 'None',
                        el('button', { type: 'button', class: 'btn small quiet', onclick: () => fix(r) }, 'Fix')
                    ]),
                    'No scans in this range.'));
            } catch (err) {
                list.replaceChildren(notice(err.message, 'error'));
            }
        }

        show.addEventListener('click', load);

        /* The report: every scan of the range (no row limit), printed to PDF by the browser. */
        function parseCsv(text) {
            const rows = [];
            let row = [], cell = '', quoted = false;
            for (let i = 0; i < text.length; i++) {
                const c = text[i];
                if (quoted) {
                    if (c === '"' && text[i + 1] === '"') { cell += '"'; i++; }
                    else if (c === '"') quoted = false;
                    else cell += c;
                } else if (c === '"') quoted = true;
                else if (c === ',') { row.push(cell); cell = ''; }
                else if (c === '\n') { row.push(cell); rows.push(row); row = []; cell = ''; }
                else if (c !== '\r') cell += c;
            }
            if (cell !== '' || row.length) { row.push(cell); rows.push(row); }
            return rows.slice(1).filter((r) => r.length >= 6).map((r) => ({
                when: r[0].replace(/^'/, ''), direction: r[1].replace(/^'/, ''), readBy: r[2], identifier: r[3].replace(/^'/, ''),
                registered: r[4] === 'registered', photo: r[5]
            }));
        }

        async function downloadPdf() {
            pdf.disabled = true;
            const label = pdf.textContent;
            pdf.textContent = 'Preparing...';
            const urls = [];
            try {
                const response = await fetch('/api/pilot/export.csv?from=' + from.value + '&to=' + to.value,
                    { headers: { Authorization: 'Bearer ' + Api.getToken() } });
                if (!response.ok) throw new Error('The report could not be made (' + response.status + ').');
                const rows = parseCsv(await response.text());

                const thumbs = new Map();
                if (withPhotos.checked) {
                    const names = rows.filter((r) => r.photo).slice(0, MAX_PHOTOS).map((r) => r.photo);
                    for (let i = 0; i < names.length; i += 6) {
                        await Promise.all(names.slice(i, i + 6).map(async (name) => {
                            try {
                                const url = await Api.imageUrl('/api/manager/gate-photo/' + encodeURIComponent(name));
                                urls.push(url);
                                thumbs.set(name, url);
                            } catch (e) { /* a deleted photo just stays a name */ }
                        }));
                    }
                }

                const count = (f) => rows.filter(f).length;
                const dateText = from.value === to.value ? from.value : from.value + ' to ' + to.value;
                const report = el('div', { id: 'field-test-report' },
                    el('h1', {}, 'Parking field test report'),
                    el('p', {}, 'Dates: ' + dateText + '. Made ' + new Date().toLocaleString() + '.'),
                    table(['Scans', 'Entries', 'Exits', 'Registered', 'Not registered', 'By camera', 'By RFID card', 'Different'],
                        [[String(rows.length), String(count((r) => r.direction === 'IN')), String(count((r) => r.direction === 'OUT')),
                            String(count((r) => r.registered)), String(count((r) => !r.registered)),
                            String(count((r) => r.readBy !== 'RFID')), String(count((r) => r.readBy === 'RFID')),
                            String(new Set(rows.map((r) => r.identifier)).size)]], ''),
                    el('h2', {}, 'All scans'),
                    table(['When', 'Direction', 'Read by', 'Plate or card', 'Registered?', 'Photo'],
                        rows.map((r) => [r.when.replace('T', ' '), r.direction, r.readBy === 'RFID' ? 'RFID card' : 'Camera', r.identifier,
                            r.registered ? 'Registered' : 'Not registered',
                            thumbs.has(r.photo) ? el('img', { src: thumbs.get(r.photo), alt: 'Scan photo', class: 'report-photo' }) : (r.photo ? 'Photo stored' : 'None')]),
                        'No scans in this range.'),
                    withPhotos.checked && rows.filter((r) => r.photo).length > MAX_PHOTOS
                        ? el('p', {}, 'Photos are shown for the first ' + MAX_PHOTOS + ' scans only. All photos stay in the system.') : '');

                const old = document.getElementById('field-test-report');
                if (old) old.remove();
                document.body.append(report);
                document.body.classList.add('printing-report');
                const cleanup = () => {
                    document.body.classList.remove('printing-report');
                    report.remove();
                    urls.forEach((u) => URL.revokeObjectURL(u));
                    window.removeEventListener('afterprint', cleanup);
                };
                window.addEventListener('afterprint', cleanup);
                await new Promise((resolve) => setTimeout(resolve, 150));   // let the pictures paint
                window.print();
            } catch (err) {
                urls.forEach((u) => URL.revokeObjectURL(u));
                list.prepend(notice(err.message, 'error'));
            } finally {
                pdf.disabled = false;
                pdf.textContent = label;
            }
        }
        pdf.addEventListener('click', downloadPdf);

        /* Fix a plate or card number the camera or reader got wrong. */
        async function fix(r) {
            const what = r.readBy === 'RFID' ? 'card number' : 'plate number';
            const value = window.prompt('Correct ' + what + ' (it was read as ' + r.identifier + '):', r.identifier);
            if (value === null || value.trim() === '' || value.trim() === r.identifier) return;
            try {
                await Api.put('/api/pilot/scans/' + r.id, { identifier: value.trim() });
                await load();
            } catch (err) {
                list.prepend(notice(err.message, 'error'));
            }
        }

        Api.get('/api/pilot/status').then(async (status) => {
            drawBanner(status);
            await load();
        }).catch((err) => banner.append(notice(err.message, 'error')));
    };
})();
