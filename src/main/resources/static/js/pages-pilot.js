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
            + 'Reservations, penalties and the normal visit log are not used. Switch the pilot on or off, or delete its data, in Admin settings > Pilot test.'));

        const banner = el('p', { class: 'pilot-state' });
        const stats = el('div', { class: 'pilot-stats' });
        const filters = el('div', { class: 'pilot-filters' });
        const list = el('div');
        root.append(banner, stats, filters, list);

        const today = isoDay(new Date());
        const from = el('input', { type: 'date', value: today, 'aria-label': 'From' });
        const to = el('input', { type: 'date', value: today, 'aria-label': 'To' });
        const show = el('button', { type: 'button', class: 'btn small' }, 'Show');
        const csv = el('button', { type: 'button', class: 'btn small quiet' }, 'Download CSV');
        filters.append(el('label', {}, 'From ', from), el('label', {}, 'To ', to), show, csv);

        let scans = [];

        function stat(label, value) {
            return el('div', { class: 'pilot-stat' }, el('b', {}, String(value)), el('span', {}, label));
        }

        function drawBanner(status) {
            banner.textContent = status.on
                ? 'Pilot mode is ON. Every scan is let through and recorded.'
                : 'Pilot mode is OFF. The gate works normally. The recorded data below is kept until it is deleted in Admin settings.';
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
                            ? el('button', { type: 'button', class: 'btn small quiet', onclick: () => window.GatePhoto.open('Scan photo', r.photo) }, 'Photo')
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

        Api.get('/api/pilot/status').then(async (status) => {
            drawBanner(status);
            await load();
        }).catch((err) => banner.append(notice(err.message, 'error')));
    };
})();
