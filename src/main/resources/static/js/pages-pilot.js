/* The Pilot test page (super admin): its own dashboard and its own scans, separate from the real Dashboard. */
(function () {
    'use strict';

    const { el, notice, table } = UI;
    const Pages = (window.Pages = window.Pages || {});
    const pad = (n) => String(n).padStart(2, '0');
    const isoDay = (d) => d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());

    Pages.pilot = function (me, root) {
        root.append(el('h1', {}, 'Pilot test'));
        root.append(el('p', { class: 'soft intro' },
            'For the deployment week. While the pilot is ON, the gate accepts every scan, registered or not, and records it here. '
            + 'Reservations, penalties and the normal visit log are not used. The data stays until you delete it.'));

        const banner = el('div', { class: 'pilot-banner' });
        const stats = el('div', { class: 'pilot-stats' });
        const filters = el('div', { class: 'pilot-filters' });
        const list = el('div');
        root.append(banner, stats, filters, list);

        const today = isoDay(new Date());
        const from = el('input', { type: 'date', value: today, 'aria-label': 'From' });
        const to = el('input', { type: 'date', value: today, 'aria-label': 'To' });
        const show = el('button', { type: 'button', class: 'btn small' }, 'Show');
        const csv = el('button', { type: 'button', class: 'btn small quiet' }, 'Download CSV');
        const wipe = el('button', { type: 'button', class: 'btn small danger' }, 'Delete all pilot data');
        filters.append(el('label', {}, 'From ', from), el('label', {}, 'To ', to), show, csv, wipe);

        let scans = [];

        function stat(label, value) {
            return el('div', { class: 'pilot-stat' }, el('b', {}, String(value)), el('span', {}, label));
        }

        function drawBanner(status) {
            banner.replaceChildren();
            banner.append(el('p', {}, el('b', {}, status.on
                ? 'Pilot mode is ON. Every scan is let through and recorded.'
                : 'Pilot mode is OFF. The gate works normally. Recorded data is kept until you delete it.')));
            banner.append(el('button', {
                type: 'button',
                class: status.on ? 'btn small danger' : 'btn small',
                onclick: () => change(status.on ? '/api/pilot/stop' : '/api/pilot/start')
            }, status.on ? 'Turn pilot OFF' : 'Turn pilot ON'));
        }

        async function change(path) {
            try {
                const status = await Api.post(path);
                window.setPilotOn && window.setPilotOn(status.on);
                drawBanner(status);
                await load();
            } catch (err) {
                banner.append(notice(err.message, 'error'));
            }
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
                    stat('Different vehicles', sum.differentVehicles));
                list.replaceChildren(table(['When', 'Direction', 'Read by', 'Plate or card', 'Registered?', 'Photo'],
                    rows.map((r) => [
                        new Date(r.when).toLocaleString(),
                        r.direction === 'AUTO' ? 'Card (automatic)' : r.direction,
                        r.readBy === 'RFID' ? 'RFID card' : 'Camera',
                        r.identifier,
                        r.registered ? 'Registered' : 'Not registered',
                        r.photo
                            ? el('button', { type: 'button', class: 'btn small quiet', onclick: async () => {
                                window.open(await Api.imageUrl('/api/manager/gate-photo/' + encodeURIComponent(r.photo)), '_blank');
                            } }, 'Photo')
                            : 'None'
                    ]),
                    'No scans in this range.'));
            } catch (err) {
                list.replaceChildren(notice(err.message, 'error'));
            }
        }

        show.addEventListener('click', load);

        csv.addEventListener('click', () => {
            const cells = (r) => [new Date(r.when).toISOString(), r.direction, r.readBy, r.identifier,
                r.registered ? 'registered' : 'not registered', r.photo || ''];
            const lines = [['when', 'direction', 'read_by', 'plate_or_card', 'registered', 'photo'].join(',')]
                .concat(scans.map((r) => cells(r).map((c) => '"' + String(c).replace(/"/g, '""') + '"').join(',')));
            const url = URL.createObjectURL(new Blob([lines.join('\n')], { type: 'text/csv' }));
            const a = el('a', { href: url, download: 'pilot-scans-' + from.value + '-to-' + to.value + '.csv' });
            document.body.append(a);
            a.click();
            a.remove();
            setTimeout(() => URL.revokeObjectURL(url), 1000);
        });

        // Deleting is permanent, so the admin must type DELETE after reading what will be lost.
        wipe.addEventListener('click', async () => {
            let status;
            try {
                status = await Api.get('/api/pilot/status');
            } catch (err) {
                list.replaceChildren(notice(err.message, 'error'));
                return;
            }
            const typed = window.prompt('WARNING: this permanently deletes ' + status.scans + ' pilot scan(s) and all their '
                + 'photos. It cannot be undone. Download the CSV first if you need the records.\n\nType DELETE to confirm:');
            if (typed !== 'DELETE') return;
            try {
                await Api.del('/api/pilot/scans');
                await load();
            } catch (err) {
                list.replaceChildren(notice(err.message, 'error'));
            }
        });

        Api.get('/api/pilot/status').then(async (status) => {
            drawBanner(status);
            await load();
        }).catch((err) => banner.append(notice(err.message, 'error')));
    };
})();
