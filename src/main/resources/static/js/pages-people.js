/*
 * Super admin: the Approvals inbox and the People pages.
 * Each person has one record with tabs: Profile, Registration card, Vehicle, Reservations, Penalties, Department.
 *   Pages.approvals  (super admin)  everything waiting for a decision: cards, vehicles, department changes
 *   Pages.people     (super admin)  the list of people; opens one person's record
 * The record is opened with window.openPerson(username), which app.js defines.
 */
(function () {
    'use strict';

    const { el, notice, badge, loading, table, field, label } = UI;
    const Pages = (window.Pages = window.Pages || {});

    const TONE = {
        APPROVED: 'good', ACTIVE: 'good', COMPLETED: 'good',
        PENDING: 'wait',
        REJECTED: 'bad', CANCELLED: 'bad', NO_SHOW: 'bad', EXPIRED: 'bad'
    };


    /* ---------- icons (simple outline icons, drawn as SVG) ---------- */

    const ICON_PATHS = {
        arrowLeft: 'M19 12H5M12 19l-7-7 7-7',
        user: 'M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2 M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8',
        userCheck: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8 M16 11l2 2 4-4',
        userX: 'M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2 M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8 M17 8l5 5 M22 8l-5 5',
        car: 'M5 17h14 M5 17a2 2 0 0 1-2-2v-4l2.5-5h13L21 11v4a2 2 0 0 1-2 2 M7 17a2 2 0 1 0 4 0 2 2 0 1 0-4 0 M13 17a2 2 0 1 0 4 0 2 2 0 1 0-4 0',
        card: 'M3 5h18v14H3z M3 10h18',
        calendar: 'M3 4h18v18H3z M16 2v4 M8 2v4 M3 10h18',
        alert: 'M10.3 3.9L1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z M12 9v4 M12 17h.01',
        building: 'M4 22V2h16v20 M9 22v-4h6v4 M8 6h.01 M12 6h.01 M16 6h.01 M8 10h.01 M12 10h.01 M16 10h.01 M8 14h.01 M16 14h.01',
        eye: 'M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z M12 9a3 3 0 1 0 0 6 3 3 0 1 0 0-6',
        download: 'M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4 M7 10l5 5 5-5 M12 15V3',
        check: 'M20 6L9 17l-5-5',
        x: 'M18 6L6 18 M6 6l12 12',
        key: 'M21 2l-2 2m-7.6 7.6a5.5 5.5 0 1 1-7.8 7.8 5.5 5.5 0 0 1 7.8-7.8z M15.5 7.5l3 3L22 7l-3-3',
        eraser: 'M20 20H7L3 16a1 1 0 0 1 0-1.4L13.6 4a1 1 0 0 1 1.4 0l5 5a1 1 0 0 1 0 1.4L12 20',
        shield: 'M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z',
        clock: 'M12 2a10 10 0 1 0 0 20 10 10 0 1 0 0-20 M12 6v6l4 2',
        coins: 'M12 2v20 M17 5H9.5a3.5 3.5 0 0 0 0 7h5a3.5 3.5 0 0 1 0 7H6',
        refresh: 'M21 12a9 9 0 1 1-3-6.7L21 8 M21 3v5h-5',
        home: 'M3 10l9-7 9 7v10a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z',
        gate: 'M3 21V9l9-6 9 6v12 M9 21v-6h6v6',
        list: 'M8 6h13 M8 12h13 M8 18h13 M3 6h.01 M3 12h.01 M3 18h.01',
        chevron: 'M6 9l6 6 6-6'
    };

    /** An outline icon as an inline SVG element. */
    function icon(name) {
        const NS = 'http://www.w3.org/2000/svg';
        const svg = document.createElementNS(NS, 'svg');
        svg.setAttribute('viewBox', '0 0 24 24');
        svg.setAttribute('class', 'icon');
        svg.setAttribute('aria-hidden', 'true');
        svg.setAttribute('focusable', 'false');
        const path = document.createElementNS(NS, 'path');
        path.setAttribute('d', ICON_PATHS[name] || ICON_PATHS.alert);
        svg.append(path);
        return svg;
    }

    UI.icon = icon;

    // Icon for each button label, so every action button looks the same wherever it appears.
    const BUTTON_ICON = {
        'Review': 'eye', 'Approve': 'check', 'Reject': 'x', 'Confirm': 'check', 'Cancel': 'x',
        'Reset password': 'key', 'Clear penalties': 'eraser', 'Deactivate': 'userX', 'Activate': 'userCheck',
        'Revoke': 'shield', 'View PDF': 'download', 'Clear': 'eraser', 'Reset': 'refresh'
    };
    const TAB_ICON = {
        'Profile': 'user', 'Registration card': 'card', 'Vehicle': 'car',
        'Reservations': 'calendar', 'Penalties': 'alert', 'Department': 'building'
    };
    const KIND_ICON = { CARD: 'card', VEHICLE: 'car', DEPARTMENT: 'building' };

    /* ---------- helpers ---------- */

    /** A button that shows errors in a pop-up and is disabled while its action runs. */
    function button(text, tone, handler) {
        const b = el('button', { type: 'button', class: 'btn small' + (tone ? ' ' + tone : '') },
            BUTTON_ICON[text] ? icon(BUTTON_ICON[text]) : null, text);
        b.addEventListener('click', () => UI.busy(b, async () => {
            try { await handler(); } catch (err) { window.alert(err.message); }
        }));
        return b;
    }

    /**
     * A dialog that asks a question. Resolves with the typed reason ('' when there is no reason box),
     * or null if the person cancels.
     */
    function ask({ title, text, reason = false, confirm = 'Confirm', danger = false }) {
        return new Promise((resolve) => {
            const scrim = el('div', { class: 'scrim' });
            const note = reason ? field('note', 'Reason (optional)', 'textarea', { required: false }) : null;
            const finish = (value) => { scrim.remove(); resolve(value); };
            scrim.append(el('div', { class: 'dialog', role: 'dialog', 'aria-modal': 'true', 'aria-label': title },
                el('h3', {}, title),
                el('p', { class: 'soft' }, text),
                note,
                el('div', { class: 'actions' },
                    el('button', { type: 'button', class: 'btn', onclick: () => finish(null) }, icon('x'), 'Cancel'),
                    el('button', {
                        type: 'button', class: 'btn' + (danger ? ' danger' : ''),
                        onclick: () => finish(note ? note.querySelector('textarea').value.trim() : '')
                    }, icon(danger ? 'alert' : 'check'), confirm))));
            scrim.addEventListener('click', (e) => { if (e.target === scrim) finish(null); });
            document.body.append(scrim);
            (note ? note.querySelector('textarea') : scrim.querySelector('.btn')).focus();
        });
    }

    /** Label/value list. */
    function facts(pairs) {
        return el('dl', { class: 'facts' }, pairs.flatMap(([k, v]) => [el('dt', {}, k), el('dd', {}, v)]));
    }

    function statusBadge(group, status) {
        return badge(label(group, status), TONE[status] || '');
    }

    function openPerson(username) {
        window.openPerson(username);
    }

    function isSuspended(u) {
        return Boolean(u.registrationBanned || (u.suspendedUntil && new Date(u.suspendedUntil) > UI.now()));
    }

    function standing(u) {
        if (u.registrationBanned) return badge('Registration banned', 'bad');
        if (isSuspended(u)) return badge('Suspended until ' + UI.formatDateTime(u.suspendedUntil), 'bad');
        if (u.warningCount > 0) return badge(u.warningCount + (u.warningCount === 1 ? ' warning' : ' warnings'), 'wait');
        return el('span', { class: 'soft' }, 'Good standing');
    }

    /* ---------- Approvals inbox ---------- */

    Pages.approvals = function (me, root) {
        root.append(el('h1', {}, 'Approvals'));
        root.append(el('p', { class: 'soft intro' },
            'Everything waiting for your decision. Review opens the person\u2019s record.'));
        const chipsBox = el('div', { class: 'chips' });
        const slot = el('div', { class: 'inbox' });
        root.append(chipsBox, slot);

        const KINDS = [['ALL', 'All'], ['CARD', 'Registration cards'], ['VEHICLE', 'Vehicles'], ['DEPARTMENT', 'Department changes']];
        const KIND_NAME = { CARD: 'Registration card', VEHICLE: 'Vehicle', DEPARTMENT: 'Department change' };
        let filter = 'ALL';
        let items = [];

        async function load() {
            slot.replaceChildren(loading());
            try {
                const [cards, vehicles, changes] = await Promise.all([
                    Api.get('/api/admin/cards?status=PENDING'),
                    Api.get('/api/manager/vehicles'),
                    Api.get('/api/admin/department-requests')
                ]);
                items = [
                    ...cards.map((c) => ({
                        kind: 'CARD', at: c.uploadedAt, username: c.ownerUsername, name: c.ownerName,
                        title: 'Registration card',
                        detail: [c.studentName, c.studentNumber ? 'No. ' + c.studentNumber : null,
                            c.studentNumberMatches === false ? 'does not match the School ID' : null,
                            c.meetings ? c.meetings.length + ' class meetings' : null].filter(Boolean).join(' \u00b7 '),
                        approve: () => Api.post('/api/admin/cards/' + c.id + '/approve'),
                        reject: (note) => Api.post('/api/admin/cards/' + c.id + '/reject', { note: note || null })
                    })),
                    ...vehicles.filter((v) => v.status === 'PENDING').map((v) => ({
                        kind: 'VEHICLE', at: v.createdAt, username: v.ownerUsername, name: v.ownerName,
                        title: 'Vehicle ' + v.identifier,
                        detail: label('vehicleType', v.vehicleType) + (v.make ? ' \u00b7 ' + v.make : ''),
                        approve: () => Api.post('/api/manager/vehicles/' + v.id + '/approve'),
                        reject: () => Api.post('/api/manager/vehicles/' + v.id + '/reject')
                    })),
                    ...changes.map((c) => ({
                        kind: 'DEPARTMENT', at: c.createdAt, username: c.username, name: c.fullName,
                        title: 'Department change',
                        detail: (c.currentDepartment ? label('department', c.currentDepartment) : 'Not set')
                            + ' \u2192 ' + label('department', c.requestedDepartment),
                        approve: () => Api.post('/api/admin/department-requests/' + c.id + '/approve'),
                        reject: (note) => Api.post('/api/admin/department-requests/' + c.id + '/reject', { note: note || null })
                    }))
                ].sort((a, b) => String(a.at).localeCompare(String(b.at)));
                draw();
                if (window.refreshApprovalCount) window.refreshApprovalCount();
            } catch (err) {
                slot.replaceChildren(notice(err.message, 'error'));
            }
        }

        function draw() {
            chipsBox.replaceChildren(...KINDS.map(([k, text]) => {
                const count = k === 'ALL' ? items.length : items.filter((i) => i.kind === k).length;
                const b = el('button', { type: 'button', class: 'chip' + (filter === k ? ' on' : '') }, text + ' (' + count + ')');
                b.addEventListener('click', () => { filter = k; draw(); });
                return b;
            }));
            const shown = items.filter((i) => filter === 'ALL' || i.kind === filter);
            slot.replaceChildren(...(shown.length
                ? shown.map(inboxItem)
                : [notice('Nothing is waiting for approval.')]));
        }

        function inboxItem(it) {
            return el('div', { class: 'card inbox-item' },
                el('div', { class: 'kind' }, icon(KIND_ICON[it.kind]), KIND_NAME[it.kind]),
                el('div', { class: 'what' },
                    el('b', {}, it.name + ' ', el('span', { class: 'soft' }, '@' + it.username)),
                    el('span', { class: 'soft' }, it.title + ' \u00b7 ' + it.detail)),
                el('div', { class: 'actions' },
                    button('Review', '', () => openPerson(it.username)),
                    button('Approve', 'good', async () => { await it.approve(); await load(); }),
                    button('Reject', 'danger', async () => {
                        const note = await ask({
                            title: 'Reject this request?',
                            text: 'The person will see the reason you write.',
                            reason: it.kind !== 'VEHICLE', confirm: 'Reject', danger: true
                        });
                        if (note === null) return;
                        await it.reject(note);
                        await load();
                    })));
        }

        load();
    };

    /* ---------- People list ---------- */

    Pages.people = function (me, root) {
        const target = window.__personToOpen;
        window.__personToOpen = null;
        if (target) return openRecord(root, target);
        return listPeople(root);
    };

    function listPeople(root) {
        root.append(el('h1', {}, 'People'));
        root.append(el('p', { class: 'soft intro' },
            'Students, faculty, personnel and staff. Open a person to see their card, vehicle, reservations and penalties.'));
        const search = field('q', 'Search', 'search', {
            required: false, hint: 'Name, username, School ID or plate number.',
            attrs: { maxlength: 60, autocomplete: 'off' }
        });
        const input = search.querySelector('input');
        const chipsBox = el('div', { class: 'chips' });
        const deptSelect = el('select', { 'aria-label': 'Filter by course or department' },
            el('option', { value: 'ALL' }, 'All courses and departments'),
            ...Object.entries(UI.LABELS.department).map(([code, text]) => el('option', { value: code }, text)));
        const slot = el('div');
        root.append(el('div', { class: 'toolbar' }, search, deptSelect), chipsBox, slot);
        let deptFilter = 'ALL';
        deptSelect.addEventListener('change', () => { deptFilter = deptSelect.value; draw(); });

        const FILTERS = [['ALL', 'Everyone'], ['STUDENT', 'Students'], ['FACULTY', 'Faculty'],
            ['PERSONNEL', 'Personnel'], ['SUSPENDED', 'Suspended']];
        let filter = 'ALL';
        let people = [];

        function matches(s) {
            if (deptFilter !== 'ALL' && s.user.department !== deptFilter) return false;
            if (filter === 'ALL') return true;
            if (filter === 'SUSPENDED') return isSuspended(s.user);
            return s.user.userType === filter;
        }

        function row(s) {
            const u = s.user;
            return [
                el('span', {},
                    el('button', { type: 'button', class: 'linkish', onclick: () => openPerson(u.username) }, u.fullName),
                    el('br'), el('span', { class: 'soft' }, '@' + u.username)),
                el('span', {}, label('userType', u.userType),
                    ...(u.department ? [el('br'), el('span', { class: 'soft' }, label('department', u.department))] : [])),
                s.plate
                    ? el('span', {}, s.plate, el('br'), el('span', { class: 'soft' }, label('vehicleStatus', s.vehicleStatus)))
                    : el('span', { class: 'soft' }, 'No vehicle'),
                standing(u),
                u.active ? badge('Active', 'good') : badge('Deactivated', 'bad')
            ];
        }

        function draw() {
            chipsBox.replaceChildren(...FILTERS.map(([k, text]) => {
                const b = el('button', { type: 'button', class: 'chip' + (filter === k ? ' on' : '') }, text);
                b.addEventListener('click', () => { filter = k; draw(); });
                return b;
            }));
            const shown = people.filter(matches).map(row);
            slot.replaceChildren(table(['Person', 'Type and department', 'Vehicle', 'Standing', 'Account'], shown,
                input.value.trim() ? 'Nobody matches that search.' : 'No one has registered yet.'));
        }

        async function load() {
            slot.replaceChildren(loading());
            try {
                people = await Api.get('/api/manager/users?q=' + encodeURIComponent(input.value.trim()));
                draw();
            } catch (err) {
                slot.replaceChildren(notice(err.message, 'error'));
            }
        }

        let timer = null;
        input.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(load, 300); });
        load();
    }

    /* ---------- one person's record ---------- */

    async function openRecord(root, username) {
        root.append(el('button', { type: 'button', class: 'back', onclick: () => window.showPeople() },
            icon('arrowLeft'), 'All people'));
        const head = el('div');
        const bar = el('div', { class: 'tabs', role: 'tablist' });
        const panel = el('div', { class: 'tab-panel', role: 'tabpanel' });
        root.append(head, bar, panel);
        head.append(loading());

        let found;
        try {
            found = (await Api.get('/api/manager/users?q=' + encodeURIComponent(username)))
                .find((s) => s.user.username === username);
            if (!found) throw new Error('That person was not found.');
        } catch (err) {
            head.replaceChildren(notice(err.message, 'error'));
            return;
        }
        const u = found.user;
        head.replaceChildren(
            el('div', { class: 'person-title' }, UI.avatar(u.fullName, u.hasAvatar, '/api/manager/users/' + u.id + '/avatar', 'large'), el('h1', {}, u.fullName)),
            el('p', { class: 'soft' },
                '@' + u.username + ' \u00b7 ' + label('userType', u.userType)
                + (u.department ? ' \u00b7 ' + label('department', u.department) : '')
                + (u.schoolId ? ' \u00b7 School ID ' + u.schoolId : '')));

        // Students have a card; students and faculty have a department. Personnel have neither.
        const tabs = [
            ['Profile', profileTab],
            ...(u.userType === 'STUDENT' ? [['Registration card', cardTab]] : []),
            ['Vehicle', vehicleTab],
            ['Reservations', reservationsTab],
            ['Penalties', penaltiesTab],
            ...(u.userType === 'STUDENT' || u.userType === 'FACULTY' ? [['Department', departmentTab]] : [])
        ];
        const buttons = tabs.map(([text], i) => {
            const b = el('button', { type: 'button', class: 'tab', role: 'tab', 'aria-selected': 'false' },
                icon(TAB_ICON[text] || 'user'), text);
            b.addEventListener('click', () => open(i));
            return b;
        });
        bar.append(...buttons);

        function open(index) {
            buttons.forEach((b, j) => b.setAttribute('aria-selected', String(j === index)));
            panel.replaceChildren(loading());
            tabs[index][1](panel, u).catch((err) => panel.replaceChildren(notice(err.message, 'error')));
        }
        open(0);
    }

    async function profileTab(panel, u) {
        const actions = [
            button('Reset password', '', async () => {
                const ok = await ask({
                    title: 'Reset password?',
                    text: 'Make a new temporary password for ' + u.fullName + '. Their old password stops working.',
                    confirm: 'Reset', danger: true
                });
                if (ok === null) return;
                const result = await Api.post('/api/manager/users/' + u.id + '/reset-password');
                panel.prepend(el('div', { class: 'notice' },
                    'Temporary password for ' + u.username + ': ',
                    el('b', { class: 'mono' }, result.temporaryPassword),
                    ' Give it to them in person. It is shown only once.'));
            })
        ];
        if (u.warningCount > 0 || isSuspended(u)) {
            actions.push(button('Clear penalties', '', async () => {
                const ok = await ask({
                    title: 'Clear penalties?',
                    text: 'Remove all warnings, the suspension and any ban for ' + u.fullName + '.',
                    confirm: 'Clear'
                });
                if (ok === null) return;
                await Api.post('/api/manager/users/' + u.id + '/clear-penalties');
                openPerson(u.username);
            }));
        }
        actions.push(u.active
            ? button('Deactivate', 'danger', async () => {
                const ok = await ask({
                    title: 'Deactivate ' + u.fullName + '?',
                    text: 'They cannot sign in, and their active reservations are cancelled.',
                    confirm: 'Deactivate', danger: true
                });
                if (ok === null) return;
                await Api.post('/api/manager/users/' + u.id + '/deactivate');
                openPerson(u.username);
            })
            : button('Activate', '', async () => {
                await Api.post('/api/manager/users/' + u.id + '/activate');
                openPerson(u.username);
            }));

        panel.replaceChildren(
            el('div', { class: 'section' },
                facts([
                    ['Full name', u.fullName],
                    ['Username', u.username],
                    ['School ID', u.schoolId || 'Not given'],
                    ['Account type', label('userType', u.userType)],
                    ['Department', u.department ? label('department', u.department) : 'Not set'],
                    ['Role', label('role', u.role)],
                    ['Member since', UI.formatDate(u.createdAt)],
                    ['Parking standing', standing(u)],
                    ['Account', u.active ? 'Active' : 'Deactivated']
                ]),
                el('div', { class: 'actions' }, actions)));
    }

    async function cardTab(panel, u) {
        const all = await Api.get('/api/admin/cards');
        const c = all.find((x) => x.ownerUsername === u.username);
        if (!c) {
            panel.replaceChildren(notice('No registration card uploaded yet.'));
            return;
        }
        // One line per class day: the first start to the last end, as reservations will use it.
        const days = new Map();
        (c.meetings || []).forEach((m) => {
            const d = days.get(m.day) || { start: m.start, end: m.end, classes: 0 };
            if (m.start < d.start) d.start = m.start;
            if (m.end > d.end) d.end = m.end;
            d.classes++;
            days.set(m.day, d);
        });
        const match = c.studentNumberMatches === true ? badge('Matches the School ID', 'good')
            : c.studentNumberMatches === false ? badge('Differs from the School ID', 'bad')
                : el('span', { class: 'soft' }, 'No School ID to compare');

        const actions = [button('View PDF', 'quiet', () =>
            Api.download('/api/admin/cards/' + c.id + '/file', 'registration-card.pdf'))];
        if (c.status !== 'APPROVED') {
            actions.push(button('Approve', 'good', async () => {
                await Api.post('/api/admin/cards/' + c.id + '/approve');
                openPerson(u.username);
            }));
        }
        if (c.status !== 'REJECTED') {
            actions.push(button('Reject', 'danger', async () => {
                const note = await ask({
                    title: 'Reject this card?',
                    text: c.status === 'APPROVED'
                        ? 'Their future class-schedule reservations will be cancelled. The person will see the reason you write.'
                        : 'The person will see the reason you write.',
                    reason: true, confirm: 'Reject', danger: true
                });
                if (note === null) return;
                await Api.post('/api/admin/cards/' + c.id + '/reject', { note: note || null });
                openPerson(u.username);
            }));
        }

        panel.replaceChildren(
            el('div', { class: 'section' },
                facts([
                    ['Status', statusBadge('cardStatus', c.status)],
                    ['Name on card', c.studentName || 'Not read'],
                    ['Student number', el('span', {}, (c.studentNumber || 'Not read') + ' ', match)],
                    ['Course', c.course || 'Not read'],
                    ['Year and block', [c.yearLevel ? 'Year ' + c.yearLevel : null, c.block ? 'Block ' + c.block : null]
                        .filter(Boolean).join(', ') || 'Not read'],
                    ['Term', c.schoolYearTerm || 'Not read'],
                    ['Uploaded', UI.formatDateTime(c.uploadedAt)],
                    ...(c.reviewNote ? [['Note to the student', c.reviewNote]] : [])
                ]),
                el('h3', {}, 'Class days (' + (c.meetings || []).length + ' meetings)'),
                el('ul', { class: 'plan-list' }, [...days.entries()].map(([day, d]) =>
                    el('li', {}, label('weekday', day) + ': ' + UI.formatClock(d.start) + ' to '
                        + UI.formatClock(d.end) + ' (' + d.classes + (d.classes === 1 ? ' class' : ' classes') + ')'))),
                el('div', { class: 'actions' }, actions)));
    }

    async function vehicleTab(panel, u) {
        const all = await Api.get('/api/manager/vehicles');
        const v = all.find((x) => x.ownerUsername === u.username);
        if (!v) {
            panel.replaceChildren(notice('No vehicle registered.'));
            return;
        }
        const actions = [];
        if (v.status === 'PENDING') {
            actions.push(button('Approve', 'good', async () => {
                await Api.post('/api/manager/vehicles/' + v.id + '/approve');
                openPerson(u.username);
            }));
            actions.push(button('Reject', 'danger', async () => {
                const ok = await ask({ title: 'Reject this vehicle?', text: 'The vehicle will not be allowed through the gate.', confirm: 'Reject', danger: true });
                if (ok === null) return;
                await Api.post('/api/manager/vehicles/' + v.id + '/reject');
                openPerson(u.username);
            }));
        }
        if (v.status === 'APPROVED') {
            actions.push(button('Revoke', 'danger', async () => {
                const ok = await ask({ title: 'Revoke this vehicle?', text: 'It will no longer be allowed through the gate.', confirm: 'Revoke', danger: true });
                if (ok === null) return;
                await Api.post('/api/manager/vehicles/' + v.id + '/revoke');
                openPerson(u.username);
            }));
        }
        // The RFID tag the gate reads together with the plate. Type it, or tap the tag on the reader and copy the id.
        const tagInput = el('input', { type: 'text', id: 'rfid-tag', class: 'mono', maxlength: 40, autocomplete: 'off',
            placeholder: 'For example 04A3B2C1', value: v.rfidTag || '', 'aria-label': 'RFID tag id' });
        const tagMessage = el('span', { class: 'soft', role: 'status' });
        const saveTag = button('Save tag', '', async () => {
            tagMessage.textContent = '';
            const saved = await Api.put('/api/manager/vehicles/' + v.id + '/rfid', { rfidTag: tagInput.value });
            v.rfidTag = saved.rfidTag;
            tagInput.value = saved.rfidTag || '';
            tagMessage.textContent = saved.rfidTag ? 'Saved.' : 'Tag removed.';
        });
        const tagEditor = el('div', { class: 'actions' }, tagInput, saveTag, tagMessage);

        panel.replaceChildren(el('div', { class: 'section' },
            facts([
                ['Plate number', el('span', { class: 'mono' }, v.identifier)],
                ['RFID tag', v.rfidTag ? el('span', { class: 'mono' }, v.rfidTag) : 'Not assigned yet'],
                ['Type', label('vehicleType', v.vehicleType)],
                ['Make, model, colour', [v.make, v.model, v.color].filter(Boolean).join(' \u00b7 ') || 'Not given'],
                ['Status', statusBadge('vehicleStatus', v.status)],
                ['Registered', UI.formatDateTime(v.createdAt)]
            ]),
            el('h3', { class: 'section' }, 'RFID tag'),
            el('p', { class: 'soft' }, 'The gate needs this tag and the plate to match before it lets the vehicle in. '
                + 'Leave it empty and press Save to remove the tag.'),
            tagEditor,
            el('div', { class: 'actions' }, actions)));
    }

    async function reservationsTab(panel, u) {
        const rows = await Api.get('/api/manager/users/' + u.id + '/reservations');
        panel.replaceChildren(rows.length
            ? table(['When', 'Vehicle', 'Status', 'Made', 'Reason'], rows.map((r) => [
                UI.formatDateTime(r.start) + ' \u2013 ' + UI.formatTime(r.end),
                r.identifier,
                statusBadge('reservationStatus', r.status),
                label('reservationSource', r.source),
                r.reason || '\u2014'
            ]), 'No reservations.')
            : notice('No reservations yet.'));
    }

    async function penaltiesTab(panel, u) {
        const all = await Api.get('/api/manager/penalties?limit=100');
        const mine = all.filter((p) => p.username === u.username);
        panel.replaceChildren(mine.length
            ? table(['When', 'Type', 'Details'], mine.map((p) => [
                UI.formatDateTime(p.createdAt), label('penaltyType', p.type), p.description || '\u2014'
            ]), 'No penalties.')
            : notice('No penalties on record.'));
    }

    async function departmentTab(panel, u) {
        const changes = await Api.get('/api/admin/department-requests');
        const pending = changes.find((c) => c.username === u.username);
        const current = el('div', { class: 'section' },
            facts([['Current', u.department ? label('department', u.department) : 'Not set yet']]));
        if (!pending) {
            panel.replaceChildren(current, notice('No change is waiting for approval.'));
            return;
        }
        panel.replaceChildren(current, el('div', { class: 'section' },
            facts([
                ['Asked for', label('department', pending.requestedDepartment)],
                ['Asked on', UI.formatDateTime(pending.createdAt)]
            ]),
            el('div', { class: 'actions' },
                button('Approve', 'good', async () => {
                    await Api.post('/api/admin/department-requests/' + pending.id + '/approve');
                    openPerson(u.username);
                }),
                button('Reject', 'danger', async () => {
                    const note = await ask({
                        title: 'Reject this change?', text: 'The person will see the reason you write.',
                        reason: true, confirm: 'Reject', danger: true
                    });
                    if (note === null) return;
                    await Api.post('/api/admin/department-requests/' + pending.id + '/reject', { note: note || null });
                    openPerson(u.username);
                }))));
    }
    /* ---------- audit trail (super admin) ---------- */

    const ACTION_NAME = {
        SETTING_CHANGED: 'Changed a setting', VEHICLE_RFID_SET: 'Set a vehicle\u2019s RFID tag', VEHICLE_RFID_CLEARED: 'Removed a vehicle\u2019s RFID tag',
        VEHICLE_APPROVED: 'Approved a vehicle', VEHICLE_REJECTED: 'Rejected a vehicle', VEHICLE_REVOKED: 'Revoked a vehicle',
        CARD_APPROVED: 'Approved a registration card', CARD_REJECTED: 'Rejected a registration card',
        CARD_VIEWED: 'Opened a registration card', PERSON_VIEWED: 'Viewed a person\u2019s record',
        DEPARTMENT_APPROVED: 'Approved a department change', DEPARTMENT_REJECTED: 'Rejected a department change',
        USER_DEACTIVATED: 'Deactivated an account', USER_ACTIVATED: 'Reactivated an account',
        PASSWORD_RESET: 'Reset a password', PENALTIES_CLEARED: 'Cleared penalties', STAFF_CREATED: 'Created a staff account'
    };

    Pages.auditLog = function (me, root) {
        root.append(el('p', { class: 'soft intro' },
            'Who approved, rejected, deactivated, reset or opened what. The 200 most recent entries, newest first.'));
        const slot = el('div');
        root.append(slot);
        slot.append(loading());
        Api.get('/api/admin/audit').then((items) => {
            slot.replaceChildren(table(['When', 'Who', 'What', 'Item', 'Details'], items.map((e) => [
                UI.formatDateTime(e.at),
                el('b', {}, e.who),
                ACTION_NAME[e.action] || e.action,
                e.target,
                e.details || '\u2014'
            ]), 'Nothing has been recorded yet.'));
        }).catch((err) => slot.replaceChildren(notice(err.message, 'error')));
    };
})();

