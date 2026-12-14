/*
 * The signed-in app: shell, menu and routing. The pages themselves live in
 * pages-user.js, pages-staff.js (and profile / password below).
 *
 * HOW TO ADD A PAGE (when a new backend feature is ready):
 *   1. Write a function  Pages.something = function (me, root) { ... }  in a pages file.
 *      It fills the "root" element and may return a cleanup function (for timers).
 *   2. Add one entry to PAGES below: id, label, which roles may see it, and the function.
 * The menu, the #hash routing and the role filtering are automatic.
 *
 * SECURITY NOTE: server text is shown with textContent (via UI.el), never innerHTML.
 * The REAL permission checks are on the server: hiding a menu item is only for convenience.
 */
(function () {
    'use strict';

    if (!Api.getToken()) {
        window.location.replace('index.html');
        return;
    }

    const { el, field, errorBox, clearErrors, showErrors, busy, label } = UI;

    const ALL = ['USER', 'PARKING_MANAGER', 'SUPER_ADMIN'];
    const STAFF = ['PARKING_MANAGER', 'SUPER_ADMIN'];

    // The menu shows pages in this order, filtered by the person's role.
    /** A page made of tabs, e.g. Vehicles has "Review" and "Capacity". Each tab is an ordinary page function. */
    function tabbed(title, tabs) {
        return function (user, root) {
            const available = tabs.filter((t) => !t.roles || t.roles.includes(user.role));
            root.append(el('h1', {}, title));
            const bar = el('div', { class: 'tabs', role: 'tablist', 'aria-label': title });
            const panel = el('div', { class: 'tab-panel', role: 'tabpanel' });
            if (available.length > 1) root.append(bar);
            root.append(panel);
            let cleanup = null;

            function open(index) {
                if (typeof cleanup === 'function') cleanup();
                cleanup = null;
                panel.replaceChildren();
                bar.querySelectorAll('button').forEach((b, j) => b.setAttribute('aria-selected', String(j === index)));
                cleanup = available[index].render(user, panel);
                const heading = panel.querySelector(':scope > h1'); // the page title is already shown above the tabs
                if (heading) heading.remove();
            }
            available.forEach((t, i) => bar.append(el('button', {
                type: 'button', role: 'tab', class: 'tab', 'aria-selected': 'false', onclick: () => open(i)
            }, t.label)));
            const wanted = window.__openTab;          // a link elsewhere (the dashboard) can ask for a tab
            window.__openTab = null;
            const start = available.findIndex((t) => t.label === wanted);
            open(start >= 0 ? start : 0);
            return () => { if (typeof cleanup === 'function') cleanup(); };
        };
    }

    // Sidebar groups: items with the same group appear under one heading, in the order listed here.
    const PAGES = [
        { id: 'dashboard', label: 'Dashboard', group: 'Today', icon: 'home', roles: STAFF, render: Pages.dashboard, wide: true },
        { id: 'gate', label: 'Gate', group: 'Today', icon: 'gate', roles: ['PARKING_MANAGER'], render: Pages.gate, wide: true },
        { id: 'activity', label: 'Gate activity', group: 'Today', icon: 'clock', roles: ['PARKING_MANAGER', 'SUPER_ADMIN'], render: Pages.activity, wide: true },
        // The parking manager runs the lot: reservations, closed days and penalties, each its own page.
        { id: 'manage-reservations', label: 'Reservations', group: 'Parking', icon: 'calendar', roles: STAFF, render: Pages.managerReservations, wide: true },
        { id: 'closed-days', label: 'Closed days', group: 'Parking', icon: 'calendar', roles: STAFF, render: Pages.closedDays, wide: true , parent: 'manage-reservations' },
        { id: 'penalties', label: 'Penalties', group: 'Parking', icon: 'alert', roles: STAFF, render: Pages.penalties, wide: true , parent: 'manage-reservations' },
        // The super admin's people work: what is waiting, every person, and the audit trail.
        { id: 'approvals', label: 'Approvals', group: 'People', icon: 'check', roles: ['SUPER_ADMIN'], render: Pages.approvals, wide: true },
        { id: 'people', label: 'All people', group: 'People', icon: 'user', roles: ['SUPER_ADMIN'], render: Pages.people, wide: true },
        { id: 'audit', label: 'Audit log', group: 'People', icon: 'eye', roles: ['SUPER_ADMIN'], render: Pages.auditLog, wide: true },
        { id: 'admin-settings', label: 'Admin settings', group: 'System', icon: 'building', roles: ['SUPER_ADMIN'], render: Pages.adminSettings, wide: true },
        { id: 'pilot', label: 'Field test', group: 'System', icon: 'list', roles: ['PARKING_MANAGER', 'SUPER_ADMIN'], render: Pages.pilot, wide: true },
        { id: 'registration', label: 'My registration', group: 'My account', icon: 'card', roles: ['USER'], render: Pages.vehicle },
        { id: 'reservations', label: 'Reservations', group: 'My account', icon: 'calendar', roles: ['USER'], render: Pages.reservations, wide: true },
        { id: 'logbook', label: 'Log book', group: 'My account', icon: 'list', roles: ['USER'], render: Pages.logbook, wide: true },
        { id: 'my-penalties', label: 'Warnings', group: 'My account', icon: 'alert', roles: ['USER'], userTypes: ['STUDENT'], render: Pages.myPenalties, wide: true },
        // Settings is opened from the account menu, not listed in the sidebar.
        { id: 'settings', label: 'Settings', roles: ALL, render: renderSettings, inMenu: false }
    ];

    const nav = document.getElementById('nav');
    const content = document.getElementById('content');
    let me = null;
    let cleanup = null;

    /* ---------- settings: appearance, profile, password ---------- */
    function renderSettings(user, root) {
        root.append(el('h1', {}, 'Settings'));
        if (user.mustChangePassword) {
            root.append(el('div', { class: 'notice caution', role: 'status' },
                'You are using a temporary password. Choose a new password to continue.'));
        } else {
            root.append(appearanceSection());
        }
        if (!user.mustChangePassword) root.append(profileSection(user));
        root.append(passwordSection(user));
    }

    function appearanceSection() {
        const current = Shared.theme.get();
        const options = [
            { value: 'light', text: 'Light' },
            { value: 'dark', text: 'Dark' },
            { value: 'system', text: 'System' }
        ];
        const group = el('fieldset', { class: 'theme-choices' },
            el('legend', {}, 'Choose how Mabini Colleges Parking looks on this device.'),
            options.map((o) => {
                const input = el('input', { type: 'radio', name: 'theme', value: o.value, checked: o.value === current });
                input.addEventListener('change', () => Shared.theme.set(o.value));
                return el('label', { class: 'theme-choice theme-' + o.value },
                    input,
                    el('span', { class: 'theme-preview', 'aria-hidden': 'true' },
                        el('i', { class: 'p-side' }), el('i', { class: 'p-main' }, el('b'), el('b'))),
                    el('span', { class: 'theme-name' }, o.text));
            }));
        return el('section', { id: 'appearance' }, el('h2', { class: 'section first' }, 'Appearance'), group);
    }

    /** An optional profile picture. Only you and the parking staff can see it, and you can remove it any time. */
    function pictureSection(user) {
        const box = errorBox();
        const holder = el('div', { class: 'avatar-holder' });
        const input = el('input', { type: 'file', id: 'avatar-file', name: 'avatar-file', accept: 'image/png,image/jpeg', hidden: true });
        const choose = el('button', { type: 'button', class: 'btn small' });
        const remove = el('button', { type: 'button', class: 'btn small quiet' }, 'Remove picture');
        let has = Boolean(user.hasAvatar);
        const showProblem = (text) => { box.textContent = text; box.hidden = false; };

        function draw() {
            holder.replaceChildren(UI.avatar(user.fullName, has, '/api/users/me/avatar', 'large'));
            choose.textContent = has ? 'Change picture' : 'Add a picture';
            remove.hidden = !has;
        }
        choose.addEventListener('click', () => input.click());
        input.addEventListener('change', async () => {
            const file = input.files && input.files[0];
            input.value = '';
            box.hidden = true;
            if (!file) return;
            if (file.size > 2 * 1024 * 1024) { showProblem('That picture is bigger than 2 MB. Choose a smaller one.'); return; }
            const data = new FormData();
            data.append('file', file);
            try {
                await busy(choose, () => Api.putForm('/api/users/me/avatar', data));
                has = true;
                draw();
            } catch (err) {
                showProblem(err.message);
            }
        });
        remove.addEventListener('click', async () => {
            box.hidden = true;
            try {
                await busy(remove, () => Api.del('/api/users/me/avatar'));
                has = false;
                draw();
            } catch (err) {
                showProblem(err.message);
            }
        });
        draw();
        return el('div', { class: 'picture-row' }, holder,
            el('div', {}, box, el('div', { class: 'actions' }, choose, remove, input),
                el('p', { class: 'soft' }, 'Optional. A JPG or PNG up to 2 MB. Only you and the parking staff can see it.')));
    }

    function profileSection(user) {
        const standing = describeStanding(user);
        // Students and faculty always see their course or department, and can change it.
        const choosesDepartment = user.role === 'USER' && (user.userType === 'STUDENT' || user.userType === 'FACULTY');
        const currentDepartment = el('dd', {}, user.department ? label('department', user.department) : 'Not set yet');
        return el('section', { id: 'profile' },
            el('h2', { class: 'section' }, 'Profile'),
            pictureSection(user),
            el('dl', { class: 'facts' },
                row('Name', user.fullName),
                row('Username', user.username),
                row('Account type', user.userType ? label('userType', user.userType) : 'Staff account'),
                row('Role', label('role', user.role)),
                choosesDepartment ? el('div', {}, el('dt', {}, 'Course or department'), currentDepartment) : null,
                user.schoolId ? row('School ID', user.schoolId) : null,
                // Parking standing and warnings apply to students only (faculty, personnel and staff are never penalised).
                user.role === 'USER' && user.userType === 'STUDENT' ? el('div', {},
                    el('dt', {}, 'Parking standing'),
                    el('dd', { class: 'status' + (standing.bad ? ' bad' : '') }, standing.text)) : null,
                user.role === 'USER' && user.userType === 'STUDENT' ? row('Warnings', String(user.warningCount)) : null,
                row('Member since', UI.formatDateTime(user.createdAt))),
            choosesDepartment ? departmentSection(user) : null);
    }

    /** Students and faculty ask for a new course or department. The super admin approves or rejects it. */
    function departmentSection(user) {
        const box = errorBox();
        const done = el('div', { class: 'notice', role: 'status', hidden: true });
        const pendingSlot = el('div', {});
        const options = [{ value: '', label: 'Choose one' }].concat(
            Object.entries(UI.LABELS.department).map(([value, text]) => ({ value, label: text })));

        const form = el('form', { novalidate: true },
            box,
            field('department', 'Course or department', 'select', {
                options, value: user.department || '',
                hint: 'Your change is sent to the super admin. It takes effect once approved.'
            }),
            el('button', { type: 'submit', class: 'btn' }, 'Request this change'));

        async function refresh() {
            const requests = await Api.get('/api/users/me/department-requests').catch(() => []);
            const waiting = requests.find((r) => r.status === 'PENDING');
            const lastDecided = requests.find((r) => r.status !== 'PENDING');
            const notes = [];
            if (waiting) {
                notes.push(el('div', { class: 'notice' },
                    'Waiting for the super admin to approve ' + label('department', waiting.requestedDepartment) + '.'));
            }
            if (lastDecided && lastDecided.status === 'REJECTED') {
                notes.push(el('div', { class: 'notice caution' },
                    'Your last request was not approved' + (lastDecided.reviewNote ? ': ' + lastDecided.reviewNote : '.')));
            }
            pendingSlot.replaceChildren(...notes);
            form.querySelector('button[type="submit"]').disabled = Boolean(waiting);
        }

        form.addEventListener('submit', async (event) => {
            event.preventDefault();
            clearErrors(form, box);
            done.hidden = true;
            const value = form.elements.department.value;
            if (!value) {
                showErrors(form, box, 'Some fields are invalid.', { department: 'Choose one of the courses or departments.' });
                return;
            }
            await busy(form.querySelector('button[type="submit"]'), async () => {
                try {
                    await Api.post('/api/users/me/department-requests', { department: value });
                    done.textContent = 'Sent to the super admin for approval.';
                    done.hidden = false;
                    await refresh();
                } catch (err) {
                    showErrors(form, box, err.message, err.fieldErrors);
                }
            });
        });

        refresh();
        return el('section', { id: 'department' },
            el('h3', { class: 'section' }, 'Change course or department'),
            pendingSlot, done, form);
    }

    function row(name, value) {
        return el('div', {}, el('dt', {}, name), el('dd', {}, value));
    }

    function describeStanding(user) {
        if (user.registrationBanned) {
            return { bad: true, text: 'Parking registration is disabled. Contact the parking office.' };
        }
        if (user.suspendedUntil && new Date(user.suspendedUntil) > UI.now()) {
            return { bad: true, text: 'Reservations suspended until ' + UI.formatDateTime(user.suspendedUntil) };
        }
        return { bad: false, text: 'Good standing' };
    }

    function passwordSection(user) {
        const box = errorBox();
        const done = el('div', { class: 'notice', role: 'status', hidden: true });

        const form = el('form', { novalidate: true },
            box,
            field('currentPassword', 'Current password', 'password', { autocomplete: 'current-password' }),
            field('newPassword', 'New password', 'password', { autocomplete: 'new-password', hint: 'At least 10 characters, with letters and numbers.' }),
            field('confirm', 'Confirm new password', 'password', { autocomplete: 'new-password' }),
            el('button', { type: 'submit', class: 'btn' }, 'Change password'));

        form.addEventListener('submit', async (event) => {
            event.preventDefault();
            clearErrors(form, box);
            done.hidden = true;
            const f = form.elements;

            if (f.newPassword.value !== f.confirm.value) {
                showErrors(form, box, 'Some fields are invalid.', { confirm: 'The passwords do not match.' });
                return;
            }

            await busy(form.querySelector('button[type="submit"]'), async () => {
                try {
                    await Api.post('/api/auth/change-password', {
                        currentPassword: f.currentPassword.value,
                        newPassword: f.newPassword.value
                    });
                    form.reset();
                    const wasForced = me.mustChangePassword;
                    me = await Api.get('/api/users/me');
                    if (wasForced && !me.mustChangePassword) {
                        window.location.hash = '';
                        startApp();
                        return;
                    }
                    done.textContent = 'Password changed.';
                    done.hidden = false;
                } catch (err) {
                    showErrors(form, box, err.message, err.fieldErrors);
                }
            });
        });

        return el('section', { id: 'password' }, el('h2', { class: 'section' }, 'Password'), done, form);
    }

    /* ---------- menu and routing ---------- */
    // The Pilot test page is in the menu while the pilot is ON (Admin settings > Pilot test), and afterwards for as long as
    // there is recorded pilot data, so the data can still be viewed.
    let pilotOn = false;
    let pilotHasData = false;
    // A strip at the top of every staff page while the field test is ON, so nobody mistakes test scans for real decisions.
    const fieldBanner = el('div', { class: 'field-banner', role: 'status' },
        el('b', {}, 'Field test is ON. '),
        'Every scan is let through and recorded. Nothing is checked against registrations or reservations. ',
        el('a', { href: '#pilot' }, 'View the scans'));
    function placeFieldBanner() {
        if (me && me.role !== 'USER' && pilotOn && !me.mustChangePassword) content.prepend(fieldBanner);
        else fieldBanner.remove();
    }
    window.setPilotOn = (on) => {
        pilotOn = !!on;
        placeFieldBanner();
        buildMenu();
        if (!pilotOn && !pilotHasData && window.location.hash === '#pilot') window.location.hash = '#dashboard';
    };
    window.setPilotData = (has) => {
        pilotHasData = !!has;
        buildMenu();
        if (!pilotOn && !pilotHasData && window.location.hash === '#pilot') window.location.hash = '#dashboard';
    };

    function visiblePages() {
        // A temporary password must be changed before anything else.
        if (me.mustChangePassword) return PAGES.filter((p) => p.id === 'settings');
        return PAGES.filter((p) => p.roles.includes(me.role) && (!p.userTypes || p.userTypes.includes(me.userType))
            && (p.id !== 'pilot' || pilotOn || pilotHasData));
    }

    // Sub-items (such as Closed days and Penalties under Reservations) open when their parent is open.
    const openParents = new Set();

    function setParentOpen(id, open) {
        if (!id) return;
        if (open) openParents.add(id); else openParents.delete(id);
        const row = nav.querySelector('[data-parent="' + id + '"]');
        if (!row) return;
        row.hidden = !open;
        const toggle = nav.querySelector('[data-toggle="' + id + '"]');
        if (toggle) {
            toggle.setAttribute('aria-expanded', String(open));
            toggle.classList.toggle('open', open);
        }
    }

    function currentPageId() {
        return window.location.hash.replace('#', '').split('/')[0];
    }

    function linkFor(p) {
        return el('a', { href: '#' + p.id, 'data-page': p.id },
            p.icon && UI.icon ? UI.icon(p.icon) : null,
            el('span', {}, p.label),
            p.id === 'approvals' ? el('span', { class: 'nav-count', hidden: true }) : null);
    }

    function buildMenu() {
        nav.replaceChildren();
        if (me.mustChangePassword) return;
        const visible = visiblePages().filter((p) => p.inMenu !== false);
        const groups = new Map();
        visible.filter((p) => !p.parent).forEach((p) => {
            const name = p.group || '';
            if (!groups.has(name)) groups.set(name, []);
            groups.get(name).push(p);
        });
        const here = PAGES.find((p) => p.id === currentPageId()) || visible[0];
        openParents.clear();
        if (here) openParents.add(here.parent || here.id);

        for (const [name, pages] of groups) {
            if (name) nav.append(el('div', { class: 'nav-section' }, name));
            nav.append(el('ul', {}, pages.map((p) => {
                const kids = visible.filter((c) => c.parent === p.id);
                if (!kids.length) return el('li', {}, linkFor(p));
                const toggle = el('button', { type: 'button', class: 'nav-chevron', 'data-toggle': p.id,
                    'aria-label': 'Show ' + p.label + ' sub-pages', 'aria-expanded': 'false' }, UI.icon('chevron'));
                toggle.addEventListener('click', (e) => { e.preventDefault(); setParentOpen(p.id, !openParents.has(p.id)); });
                const row = el('ul', { class: 'nav-group-items', 'data-parent': p.id }, kids.map((c) => el('li', {}, linkFor(c))));
                return el('li', {}, el('div', { class: 'nav-parent' }, linkFor(p), toggle), row);
            })));
        }
        openParents.forEach((id) => setParentOpen(id, true));
        if (me.role === 'SUPER_ADMIN') refreshApprovalCount();
    }

    /** The number of things waiting for the super admin, shown beside Approvals in the menu. */
    async function refreshApprovalCount() {
        const link = nav.querySelector('[data-page="approvals"]');
        if (!link || !me || me.role !== 'SUPER_ADMIN') return;
        try {
            const [cards, vehicles, changes] = await Promise.all([
                Api.get('/api/admin/cards?status=PENDING'),
                Api.get('/api/manager/vehicles'),
                Api.get('/api/admin/department-requests')
            ]);
            const total = cards.length + vehicles.filter((v) => v.status === 'PENDING').length + changes.length;
            let count = link.querySelector('.nav-count');
            if (!count) {
                count = el('span', { class: 'badge wait nav-count' });
                link.append(count);
            }
            count.textContent = String(total);
            count.hidden = total === 0;
            window.__approvalTotal = total;                       // the Control center list shows it too
            window.dispatchEvent(new Event('approvals-count'));
        } catch (e) { /* not critical: the menu just shows no count */ }
    }
    window.refreshApprovalCount = refreshApprovalCount;

    /** Goes to the People list, even when it is already the current page. */
    window.showPeople = () => {
        window.__personToOpen = null;
        if (window.location.hash === '#people') showPage();
        else window.location.hash = '#people';
    };

    /** Opens one person's record on the People page. Used by Approvals and by the People list. */
    window.openPerson = (username) => {
        window.__personToOpen = username;
        if (window.location.hash === '#people') showPage();
        else window.location.hash = '#people';
    };


    /** Ask the server what time it is, so rules about "now" follow the server (and the demo clock). */
    async function syncTime() {
        if (me.mustChangePassword) return;
        try {
            const t = await Api.get('/api/time');
            UI.setServerTime(t.now);
        } catch (e) { /* not critical: keep the last known offset */ }
    }

    let renderCount = 0;
    async function showPage() {
        const count = ++renderCount;
        await syncTime();
        if (count !== renderCount) return; // a newer navigation took over
        const pages = visiblePages();
        const wanted = window.location.hash.replace('#', '').split('/')[0];
        const page = pages.find((p) => p.id === wanted) || pages[0];

        if (cleanup) { cleanup(); cleanup = null; }

        nav.querySelectorAll('a').forEach((a) => {
            if (a.dataset.page === page.id) a.setAttribute('aria-current', 'page');
            else a.removeAttribute('aria-current');
        });
        if (page.parent || page.id) setParentOpen(page.parent || page.id, true);

        content.replaceChildren();
        content.classList.toggle('wide', Boolean(page.wide));
        const result = page.render(me, content);
        if (typeof result === 'function') cleanup = result;
        placeFieldBanner();
        document.title = page.label + ' - Mabini Colleges Parking';
        closeMenus();
    }

    /* ---------- account menu and mobile drawer ---------- */
    const sidebar = document.getElementById('sidebar');
    const userButton = document.getElementById('user-button');
    const userMenu = document.getElementById('user-menu');
    const menuToggle = document.getElementById('menu-toggle');

    function setUserMenu(open) {
        userMenu.hidden = !open;
        userButton.setAttribute('aria-expanded', String(open));
    }
    function closeMenus() {
        setUserMenu(false);
        sidebar.classList.remove('open');
        menuToggle.setAttribute('aria-expanded', 'false');
    }
    userButton.addEventListener('click', () => setUserMenu(userMenu.hidden));
    menuToggle.addEventListener('click', () => {
        const open = !sidebar.classList.contains('open');
        sidebar.classList.toggle('open', open);
        menuToggle.setAttribute('aria-expanded', String(open));
    });
    document.addEventListener('click', (event) => {
        if (!userMenu.hidden && !event.target.closest('.user')) setUserMenu(false);
    });
    document.addEventListener('keydown', (event) => {
        if (event.key === 'Escape' && !userMenu.hidden) { setUserMenu(false); userButton.focus(); }
    });
    document.getElementById('menu-settings').addEventListener('click', () => setUserMenu(false));

    function startApp() {
        document.getElementById('who-name').textContent = me.fullName;
        document.getElementById('who-role').textContent = label('role', me.role);
        document.getElementById('menu-username').textContent = '@' + me.username;
        document.getElementById('avatar').textContent = (me.fullName || me.username || '?').trim().charAt(0).toUpperCase();
        document.getElementById('menu-settings').hidden = me.mustChangePassword;
        buildMenu();
        if (me.role !== 'USER') {
            const refreshFieldTest = () => Api.get('/api/pilot/status').then((s) => {
                const changed = pilotOn !== !!s.on || pilotHasData !== s.scans > 0;
                pilotOn = !!s.on; pilotHasData = s.scans > 0;
                placeFieldBanner();
                if (changed) buildMenu();
            }).catch(() => {});
            refreshFieldTest();
            setInterval(refreshFieldTest, 60000);   // another person may switch it on or off
        }
        showPage();
        content.focus();
    }

    document.getElementById('logout').addEventListener('click', () => {
        Api.clearToken();
        window.location.replace('index.html');
    });

    window.addEventListener('hashchange', () => { showPage(); content.focus(); });

    /* ---------- start ---------- */
    Api.get('/api/users/me')
        .then((user) => { me = user; startApp(); })
        .catch((err) => {
            // A 401 already redirected to the login page inside Api. Anything else: say so.
            content.replaceChildren(
                el('h1', {}, 'Cannot load your account'),
                el('div', { class: 'notice error', role: 'alert' }, err.message),
                el('button', { type: 'button', class: 'btn', onclick: () => window.location.reload() }, 'Try again'));
        });
})();
