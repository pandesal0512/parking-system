/* Pages for regular users: my registration (vehicle and card), reservations, log book. */
(function () {
    'use strict';

    const { el, notice, badge, loading, table, field, errorBox, clearErrors, showErrors, busy, label } = UI;
    const Pages = (window.Pages = window.Pages || {});

    const STATUS_TONE = { APPROVED: 'good', PENDING: 'wait', REJECTED: 'bad', REVOKED: 'bad' };

    /* =====================================================================
       Registration card helpers (students): the card, its schedule, and the upload form
       ===================================================================== */
    const planDayFmt = new Intl.DateTimeFormat('en-PH', {weekday: 'short', month: 'short', day: 'numeric'});

    /** "2026-12-03" as "Thu, Dec 3". */
    function planDayLabel(iso) {
        const [y, m, d] = String(iso).split('-').map(Number);
        return planDayFmt.format(new Date(y, m - 1, d));
    }

    function cardNotice(card) {
        if (card.status === 'APPROVED') {
            return el('div', {class: 'notice', role: 'status'}, card.autoReserve
                ? ['Approved. Your class days are reserved for you automatically. See them on the ',
                    el('a', {href: '#reservations'}, 'Reservations page'), ', where you can also remove a day or turn this off.']
                : ['Approved. Automatic reservation is off. You can ',
                    el('a', {href: '#reservations'}, 'reserve your class days'), ' on the Reservations page.']);
        }
        if (card.status === 'REJECTED') {
            return notice('The super admin did not approve this card' + (card.reviewNote ? ': ' + card.reviewNote : '.')
                + ' Upload the correct card below.', 'caution');
        }
        return notice('Waiting for the super admin to approve your card. Once it is approved, you can reserve your class days on the Reservations page.');
    }

    function scheduleTable(meetings) {
        const rows = (meetings || []).map((m) => [
            label('weekday', m.day),
            el('span', {class: 'nowrap'}, UI.formatClock(m.start) + ' to ' + UI.formatClock(m.end)),
            [m.code, m.title].filter(Boolean).join(' - ')
        ]);
        return table(['Day', 'Time', 'Subject'], rows, 'No classes were found on the card.');
    }

    /** Upload (or replace) the card. `after(message)` is called when it worked. */
    function cardUploadForm(card, after) {
        const box = errorBox();
        const form = el('form', {novalidate: true},
            box,
            field('card', card ? 'Upload a new registration card (PDF)' : 'Registration card (PDF)', 'file', {
                required: false, attrs: {accept: 'application/pdf,.pdf'},
                hint: card ? 'A new card is sent to the super admin for approval again.'
                    : 'Print it from the student portal as a PDF. The super admin checks it, and your class schedule is read from it.'
            }),
            el('button', {type: 'submit', class: 'btn'}, card ? 'Replace card' : 'Upload card'));
        form.addEventListener('submit', async (event) => {
            event.preventDefault();
            clearErrors(form, box);
            const file = form.elements.card.files[0];
            if (!file) {
                showErrors(form, box, 'Some fields are invalid.', {card: 'Choose the PDF file first.'});
                return;
            }
            await busy(form.querySelector('button[type="submit"]'), async () => {
                try {
                    const data = new FormData();
                    data.append('file', file);
                    await Api.upload('/api/schedule/card', data);
                    await after('Card uploaded. The super admin will check it.');
                } catch (err) {
                    showErrors(form, box, err.message, err.fieldErrors);
                }
            });
        });
        return form;
    }

    /** The student's card with its status and schedule, and the form to replace it. */
    function cardPanel() {
        const slot = el('div', {}, loading());

        async function load(message) {
            let card = null;
            try {
                card = await Api.get('/api/schedule/card');
            } catch (err) {
                if (!(err.status === 404 && err.code === 'NO_CARD')) {
                    slot.replaceChildren(el('h2', {class: 'section'}, 'Registration card'), notice(err.message, 'error'));
                    return;
                }
            }
            const parts = [el('h2', {class: 'section'}, 'Registration card')];
            if (message) parts.push(notice(message));
            if (!card) {
                parts.push(notice('You have not uploaded your registration card yet. Upload it to reserve your class days in one go.', 'caution'));
            } else {
                parts.push(cardNotice(card));
                parts.push(scheduleTable(card.meetings));
            }
            parts.push(cardUploadForm(card, load));
            slot.replaceChildren(...parts);
        }

        load();
        return slot;
    }
    const RESERVATION_TONE = { PENDING: 'wait', ACTIVE: 'good', REJECTED: 'bad', EXPIRED: '', COMPLETED: '', CANCELLED: '', NO_SHOW: 'bad' };

    /* =====================================================================
       My registration
       ===================================================================== */
    Pages.vehicle = function (me, root) {
        root.append(el('h1', {}, 'My registration'));
        const body = el('div');
        root.append(body);

        async function refresh(message) {
            body.replaceChildren(loading());
            try {
                const vehicle = await Api.get('/api/vehicles/me');
                showVehicle(vehicle, message);
            } catch (err) {
                if (err.status === 404 && err.code === 'NO_VEHICLE') await showRegister();
                else body.replaceChildren(notice(err.message, 'error'));
            }
        }

        async function showRegister() {
            // Students register their vehicle together with their registration card.
            const student = me.userType === 'STUDENT';
            let hasCard = false;
            if (student) {
                try {
                    await Api.get('/api/schedule/card');
                    hasCard = true;
                } catch (err) { /* no card yet */
                }
            }
            body.replaceChildren(
                notice(student && !hasCard
                    ? 'You have not registered a vehicle yet. Register one together with your registration card to start reserving parking.'
                    : 'You have not registered a vehicle yet. Register one to start reserving parking.'),
                vehicleForm(null, student ? (hasCard ? 'optional' : 'required') : null));
        }

        function showVehicle(v, message) {
            const parts = [];
            if (message) parts.push(notice(message));
            parts.push(statusNotice(v));
            parts.push(el('dl', { class: 'facts' },
                row('Vehicle type', label('vehicleType', v.vehicleType)),
                row('Plate number', v.identifier),
                row('RFID tag', v.rfidTag ? v.rfidTag : 'Not assigned yet. The super admin gives you a tag.'),
                v.make ? row('Make', v.make) : null,
                v.model ? row('Model', v.model) : null,
                v.color ? row('Color', v.color) : null,
                el('div', {}, el('dt', {}, 'Status'),
                    el('dd', {}, badge(label('vehicleStatus', v.status), STATUS_TONE[v.status])))));

            if (me.userType === 'STUDENT') parts.push(cardPanel());

            if (v.status !== 'REVOKED') {
                parts.push(el('h2', { class: 'section' }, 'Edit details'));
                parts.push(vehicleForm(v));
            }
            body.replaceChildren(...parts);
        }

        function statusNotice(v) {
            switch (v.status) {
                case 'PENDING':
                    return notice('Waiting for approval by the parking office. You can reserve parking once it is approved.');
                case 'APPROVED':
                    return el('div', { class: 'notice', role: 'status' },
                        'Approved. You can now ', el('a', { href: '#reservations' }, 'reserve parking'), '.');
                case 'REJECTED':
                    return notice('Rejected by the parking office. Fix the details below and save to send it for approval again.', 'caution');
                default:
                    return notice('This vehicle was revoked by the parking office. Contact them to restore it.', 'error');
            }
        }

        function row(name, value) {
            return el('div', {}, el('dt', {}, name), el('dd', {}, value));
        }

        /** cardMode: 'required' (a student with no card yet), 'optional' (card already uploaded), or null (no card needed). */
        function vehicleForm(existing, cardMode) {
            const box = errorBox();
            const form = el('form', { novalidate: true },
                box,
                field('vehicleType', 'Vehicle type', 'select',
                    { options: UI.typeOptions(true), value: existing ? existing.vehicleType : '' }),
                field('identifier', 'Plate number', 'text', {
                    value: existing ? existing.identifier : '',
                    hint: 'Letters and numbers only, for example ABC 1234. For an e-trike without a plate, use its body number.',
                    attrs: { maxlength: 30, autocapitalize: 'characters' }
                }),
                field('make', 'Make (optional)', 'text', { required: false, value: existing && existing.make, attrs: { maxlength: 50 } }),
                field('model', 'Model (optional)', 'text', { required: false, value: existing && existing.model, attrs: { maxlength: 50 } }),
                field('color', 'Color (optional)', 'text', { required: false, value: existing && existing.color, attrs: { maxlength: 30 } }),
                cardMode ? field('card', cardMode === 'required' ? 'Registration card (PDF)' : 'Registration card (PDF, optional)', 'file', {
                    required: false, attrs: {accept: 'application/pdf,.pdf'},
                    hint: 'Print it from the student portal as a PDF. The super admin approves it, and your class schedule is read from it.'
                }) : null,
                existing ? el('p', { class: 'hint-block' },
                    'Changing the plate number or vehicle type sends the vehicle for approval again.') : null,
                el('button', { type: 'submit', class: 'btn' }, existing ? 'Save changes' : 'Register vehicle'));

            form.addEventListener('submit', async (event) => {
                event.preventDefault();
                clearErrors(form, box);
                const f = form.elements;
                const file = cardMode ? f.card.files[0] : null;
                if (cardMode === 'required' && !file) {
                    showErrors(form, box, 'Some fields are invalid.', {card: 'Upload your registration card (a PDF from the student portal).'});
                    return;
                }
                const button = form.querySelector('button[type="submit"]');
                await busy(button, async () => {
                    try {
                        if (file) {
                            const data = new FormData();
                            data.append('file', file);
                            await Api.upload('/api/schedule/card', data);
                        }
                        await (existing ? Api.put : Api.post)('/api/vehicles/me', {
                            vehicleType: f.vehicleType.value || null,
                            identifier: f.identifier.value,
                            make: f.make.value,
                            model: f.model.value,
                            color: f.color.value
                        });
                        await refresh(existing ? 'Changes saved.' : 'Vehicle registered.');
                    } catch (err) {
                        showErrors(form, box, err.message, err.fieldErrors);
                    }
                });
            });
            return form;
        }

        refresh();
    };

    /* =====================================================================
       Reservations
       ===================================================================== */
    /* =====================================================================
       Reservation calendar: tap one day, or the first and last day of a run
       ===================================================================== */
    const MAX_DAYS_AHEAD = 7; // must match app.reservation.max-days-ahead
    const WEEKDAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
    const monthFmt = new Intl.DateTimeFormat('en-PH', { month: 'long', year: 'numeric' });
    const dayShortFmt = new Intl.DateTimeFormat('en-PH', { month: 'short', day: 'numeric' });
    const dayShort = (d) => dayShortFmt.format(d);

    /** The given day at an "HH:mm" time, in local time. */
    function atTime(day, hhmm) {
        const [h, m] = hhmm.split(':').map(Number);
        return new Date(day.getFullYear(), day.getMonth(), day.getDate(), h, m);
    }

    const isoDay = (d) => d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');

    /**
     * opts (optional): daysAhead (how far the calendar reaches), hint (text under it), pickClosed (closed days can
     * still be tapped, so staff can select them to reopen). Staff use this same calendar on the Closed days page.
     */
    function buildRangeCalendar(today, onChange, closed, opts) {
        const o = opts || {};
        const lastDay = new Date(today.getFullYear(), today.getMonth(), today.getDate() + (o.daysAhead || MAX_DAYS_AHEAD));
        let shown = new Date(today.getFullYear(), today.getMonth(), 1);
        let first = null;
        let last = null;

        const title = el('strong', { class: 'cal-title' });
        const grid = el('div', { class: 'cal-grid' });
        const hint = el('p', {class: 'soft cal-hint'}, o.hint ||
            'Tap a day to reserve it. For several days in a row, tap the first day, then the last day. Holidays (crossed out) cannot be reserved.');
        const prev = el('button', { type: 'button', class: 'btn small quiet', 'aria-label': 'Previous month' }, '\u2039');
        const next = el('button', { type: 'button', class: 'btn small quiet', 'aria-label': 'Next month' }, '\u203A');
        prev.addEventListener('click', () => { shown = new Date(shown.getFullYear(), shown.getMonth() - 1, 1); draw(); });
        next.addEventListener('click', () => { shown = new Date(shown.getFullYear(), shown.getMonth() + 1, 1); draw(); });

        /** The selected days, first to last (one day if only one was tapped). */
        function days() {
            if (!first) return [];
            const end = last || first;
            const out = [];
            for (let d = new Date(first); d <= end; d = new Date(d.getFullYear(), d.getMonth(), d.getDate() + 1)) {
                out.push(new Date(d));
            }
            return out;
        }

        function tap(date) {
            if (!first || last) { first = date; last = null; }   // start a new selection
            else if (date < first) { last = first; first = date; } // tapped earlier: that becomes the first day
            else { last = date; }                                  // second tap: the last day (same day = one day)
            draw();
            onChange();
        }

        function draw() {
            title.textContent = monthFmt.format(shown);
            prev.disabled = shown <= new Date(today.getFullYear(), today.getMonth(), 1);
            next.disabled = new Date(shown.getFullYear(), shown.getMonth() + 1, 1) > lastDay;

            const cells = WEEKDAYS.map((n) => el('span', { class: 'cal-weekday', 'aria-hidden': 'true' }, n));
            const offset = new Date(shown.getFullYear(), shown.getMonth(), 1).getDay();
            for (let i = 0; i < offset; i++) cells.push(el('span', { class: 'cal-blank' }));

            const count = new Date(shown.getFullYear(), shown.getMonth() + 1, 0).getDate();
            for (let n = 1; n <= count; n++) {
                const date = new Date(shown.getFullYear(), shown.getMonth(), n);
                const sunday = date.getDay() === 0;                       // no classes on Sundays
                const holiday = sunday ? 'Sunday, no classes' : closed.get(isoDay(date));
                const open = date >= today && date <= lastDay && !sunday && (o.pickClosed || !holiday);
                const isEdge = (first && date.getTime() === first.getTime()) || (last && date.getTime() === last.getTime());
                const inside = first && last && date > first && date < last;
                const classes = ['cal-day'];
                if (date.getTime() === today.getTime()) classes.push('today');
                if (holiday) classes.push('holiday');
                if (isEdge) classes.push('picked');
                if (inside) classes.push('in-range');
                const button = el('button', {
                    type: 'button', class: classes.join(' '),
                    'aria-label': dayShort(date) + (holiday ? ', holiday: ' + holiday + ', closed' : '') + (isEdge ? ', selected' : ''),
                    title: holiday ? holiday + ' (no reservations)' : null
                }, String(n));
                button.disabled = !open;
                button.addEventListener('click', () => tap(date));
                cells.push(button);
            }
            grid.replaceChildren(...cells);
        }

        draw();
        return {
            element: el('div', { class: 'calendar' }, el('div', { class: 'cal-head' }, prev, title, next), grid, hint),
            days,
            clear() { first = null; last = null; draw(); }
        };
    }

    Pages.rangeCalendar = buildRangeCalendar;
    Pages.dayShort = dayShort;
    Pages.isoDay = isoDay;

    Pages.reservations = function (me, root) {
        const spacesSlot = el('div', {}, loading());
        const top = el('div');
        const list = el('div');
        root.append(
            el('h1', {}, 'Reservations'),
            el('h2', { class: 'section first' }, 'Spaces right now'),
            spacesSlot,
            el('h2', { class: 'section' }, 'Reserve parking'),
            top,
            list);
        let vehicle = null;
        let scheduleMeetings = [];   // the class meetings of an approved registration card (students)

        async function init() {
            top.replaceChildren(loading());
            try {
                vehicle = await Api.get('/api/vehicles/me');
            } catch (err) {
                if (err.status === 404 && err.code === 'NO_VEHICLE') {
                    top.replaceChildren(el('div', { class: 'notice caution', role: 'status' },
                        'Register your vehicle before you reserve parking. ',
                        el('a', {href: '#registration'}, 'Register a vehicle'), '.'));
                } else {
                    top.replaceChildren(notice(err.message, 'error'));
                }
                loadList();
                return;
            }

            if (vehicle.status !== 'APPROVED') {
                top.replaceChildren(el('div', { class: 'notice caution', role: 'status' },
                    'Your vehicle is not approved yet (' + label('vehicleStatus', vehicle.status).toLowerCase()
                    + '). You can reserve parking once it is approved. ',
                    el('a', {href: '#registration'}, 'View my registration'), '.'));
            } else {
                let closed = new Map();
                try {
                    closed = new Map((await Api.get('/api/holidays')).map((h) => [h.date, h.name]));
                } catch (err) { /* no list: the server still refuses holidays */
                }
                const parts = [];
                if (me.userType === 'STUDENT') parts.push(await scheduleSection());
                parts.push(buildForm(closed));
                top.replaceChildren(...parts);
                checkAvailability();
            }
            loadList();
        }

        /** Students: reserve every class day from the approved registration card, removing the days they do not want. */
        async function scheduleSection() {
            const section = el('div', {class: 'schedule-section'});
            let card = null;
            try {
                card = await Api.get('/api/schedule/card');
            } catch (err) {
                if (!(err.status === 404 && err.code === 'NO_CARD')) {
                    section.append(notice(err.message, 'error'));
                    return section;
                }
            }
            if (!card) {
                section.append(el('div', {class: 'notice caution', role: 'status'},
                    'Upload your registration card to reserve all your class days at once. ',
                    el('a', {href: '#registration'}, 'Upload it on My registration'),
                    '. Until then, a day you reserve below needs a reason.'));
                return section;
            }
            if (card.status !== 'APPROVED') {
                section.append(el('div', {class: 'notice caution', role: 'status'},
                    card.status === 'REJECTED'
                        ? 'Your registration card was not approved' + (card.reviewNote ? ': ' + card.reviewNote : '.') + ' '
                        : 'Your registration card is waiting for the super admin. ',
                    el('a', {href: '#registration'}, 'View my card'),
                    '. Until it is approved, a day you reserve below needs a reason.'));
                return section;
            }

            scheduleMeetings = card.meetings;
            const resultSlot = el('div');
            const planSlot = el('div');
            const startButton = el('button', {type: 'button', class: 'btn'}, 'Reserve all my class days');
            startButton.addEventListener('click', () => busy(startButton, showPlan));

            // Automatic reservation: off by default. The student switches it on.
            const autoBox = el('input', {type: 'checkbox', id: 'auto-reserve', checked: card.autoReserve === true});
            const autoSlot = el('div');
            autoBox.addEventListener('change', () => {
                const wanted = autoBox.checked;
                autoBox.disabled = true;
                autoSlot.replaceChildren();
                Api.post('/api/schedule/auto', {enabled: wanted}).then(async () => {
                    autoSlot.replaceChildren(notice(wanted
                        ? 'Automatic reservation is on. Your class days are reserved for you.'
                        : 'Automatic reservation is off. Days already reserved stay until you cancel them, and no new ones are added.'));
                    await loadList();
                }).catch((err) => {
                    autoBox.checked = !wanted;
                    autoSlot.replaceChildren(notice(err.message, 'error'));
                }).finally(() => {
                    autoBox.disabled = false;
                });
            });
            section.append(
                el('h3', {class: 'section first'}, 'Your class days'),
                el('p', {class: 'soft'}, 'Your class days are reserved for you automatically from your approved schedule, '
                    + 'and approved right away when there is space. Cancel any day you will not come. '
                    + 'A day you cancel stays cancelled.'),
                el('label', {
                    class: 'check-line',
                    for: 'auto-reserve'
                }, autoBox, ' Reserve my class days automatically'),
                autoSlot,
                el('p', {class: 'soft'}, 'Turned it off, or removed a day and want it back? Choose the days yourself:'),
                startButton, resultSlot, planSlot);
            return section;

            function planStatus(d, trimmed) {
                const tone = {
                    AVAILABLE: ['Space available', 'good'], ALREADY_RESERVED: ['Already reserved', 'wait'],
                    FULL: ['Full', 'bad'], CLOSED: ['Closed', 'bad']
                }[d.status] || [d.status, ''];
                return el('span', {}, badge(tone[0], tone[1]),
                    d.message ? el('br') : null,
                    d.message ? el('span', {class: 'soft'}, d.message) : null,
                    trimmed ? el('br') : null,
                    trimmed ? el('span', {class: 'soft'}, 'Reserved for the longest time allowed.') : null);
            }

            function resultNotice(results) {
                const ok = results.filter((r) => r.reserved).map((r) => planDayLabel(r.date));
                const failed = results.filter((r) => !r.reserved);
                const parts = [];
                if (ok.length) {
                    parts.push(notice('Reserved ' + ok.length + (ok.length === 1 ? ' day' : ' days') + ': ' + ok.join(', ')
                        + '. They are approved. Show your plate at the gate during these times.'));
                }
                if (failed.length) {
                    parts.push(el('div', {class: 'notice caution', role: 'status'}, 'Not reserved:',
                        el('ul', {class: 'plan-list'}, failed.map((r) => el('li', {}, planDayLabel(r.date) + ': ' + r.message)))));
                }
                return el('div', {}, ...parts);
            }

            async function showPlan() {
                resultSlot.replaceChildren();
                planSlot.replaceChildren(loading());
                let days;
                try {
                    days = await Api.get('/api/schedule/plan');
                } catch (err) {
                    planSlot.replaceChildren(notice(err.message, 'error'));
                    return;
                }
                if (days.length === 0) {
                    planSlot.replaceChildren(notice('You have no class days left in the next ' + MAX_DAYS_AHEAD + ' days.'));
                    return;
                }

                // Every day that can be reserved starts ticked. Untick a day to leave it out.
                const boxes = [];
                const rows = days.map((d) => {
                    const available = d.status === 'AVAILABLE';
                    const box = el('input', {
                        type: 'checkbox', checked: available, disabled: !available,
                        'aria-label': 'Reserve ' + planDayLabel(d.date)
                    });
                    boxes.push({box, date: d.date});
                    return [
                        el('span', {class: 'check-cell'}, box),
                        el('span', {class: 'nowrap'}, planDayLabel(d.date)),
                        el('span', {class: 'nowrap'}, UI.formatTime(d.start) + ' to ' + UI.formatTime(d.end)),
                        d.subjects.length ? d.subjects.join(', ') : d.classes + (d.classes === 1 ? ' class' : ' classes'),
                        planStatus(d, d.trimmed)
                    ];
                });

                const reserveButton = el('button', {type: 'button', class: 'btn'});
                const closeButton = el('button', {type: 'button', class: 'btn quiet'}, 'Close');
                const refreshButton = () => {
                    const n = boxes.filter((b) => b.box.checked).length;
                    reserveButton.textContent = n === 1 ? 'Reserve 1 day' : 'Reserve ' + n + ' days';
                    reserveButton.disabled = n === 0;
                };
                boxes.forEach((b) => b.box.addEventListener('change', refreshButton));
                refreshButton();
                closeButton.addEventListener('click', () => planSlot.replaceChildren());
                reserveButton.addEventListener('click', () => busy(reserveButton, async () => {
                    const dates = boxes.filter((b) => b.box.checked).map((b) => b.date);
                    try {
                        const results = await Api.post('/api/schedule/reserve', {dates});
                        planSlot.replaceChildren();
                        resultSlot.replaceChildren(resultNotice(results));
                        await loadList();
                        await checkAvailability();
                    } catch (err) {
                        resultSlot.replaceChildren(notice(err.message, 'error'));
                    }
                }));

                planSlot.replaceChildren(el('div', {class: 'plan-box'},
                    el('p', {class: 'soft'}, 'Untick any day you do not want to reserve.'),
                    table(['Reserve', 'Day', 'Parking time', 'Classes', 'Status'], rows, 'No class days.'),
                    el('div', {class: 'actions'}, reserveButton, closeButton)));
            }
        }

        function buildForm(closed) {
            const now = UI.now();
            const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
            const box = errorBox();
            const doneBox = el('div', { class: 'notice', role: 'status', hidden: true });
            const availability = el('p', { class: 'availability', role: 'status' });
            const cal = buildRangeCalendar(today, () => check(), closed);
            // A student must explain a reservation outside their class schedule (faculty and personnel never do).
            const reasonField = field('reason', 'Reason', 'textarea', {
                required: false, attrs: {maxlength: 255, rows: 3},
                hint: 'This time is outside your class schedule. Tell the parking office why you need to park, so they can approve it.'
            });
            reasonField.hidden = true;

            const form = el('form', { novalidate: true },
                box,
                doneBox,
                el('p', { class: 'soft' }, 'Reserving a space for your ', label('vehicleType', vehicle.vehicleType).toLowerCase(),
                    ' (', vehicle.identifier, '). One reservation per day. The parking office approves each one, and you can use it at the gate once it is approved.'),
                cal.element,
                el('div', { class: 'toolbar' },
                    field('arrive', 'Arrive', 'time', { value: '08:00' }),
                    field('leave', 'Leave', 'time', { value: '10:00' })),
                availability,
                reasonField,
                el('button', { type: 'submit', class: 'btn' }, 'Reserve parking'));

            // Sundays and closed days stay out of a run of days: they are skipped, not refused.
            const isClosedDay = (d) => d.getDay() === 0 || closed.has(isoDay(d));
            const openDays = () => cal.days().filter((d) => !isClosedDay(d));
            const skippedNote = () => {
                const skipped = cal.days().filter(isClosedDay);
                return skipped.length ? ' Closed days left out: ' + skipped.map(dayShort).join(', ') + '.' : '';
            };

            const DAY_NAMES = ['SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'];

            /** The class hours of that weekday: first class start to last class end, or null with no class. */
            function classWindow(day) {
                const list = scheduleMeetings.filter((m) => m.day === DAY_NAMES[day.getDay()]);
                if (!list.length) return null;
                return {
                    start: list.map((m) => m.start.slice(0, 5)).sort()[0],
                    end: list.map((m) => m.end.slice(0, 5)).sort().slice(-1)[0]
                };
            }

            function needsReason() {
                if (me.userType !== 'STUDENT') return false;
                const f = form.elements;
                const days = openDays();
                if (!days.length || !f.arrive.value || !f.leave.value) return false;
                return days.some((d) => {
                    const w = classWindow(d);
                    return !w || f.arrive.value < w.start || f.leave.value > w.end;
                });
            }

            async function check() {
                reasonField.hidden = !needsReason();
                const f = form.elements;
                const days = openDays();
                availability.className = 'availability';
                if (cal.days().length > 0 && days.length === 0) {
                    availability.className = 'availability bad';
                    availability.textContent = 'Those days are closed. Pick another day.';
                    return;
                }
                if (days.length === 0 || !f.arrive.value || !f.leave.value) { availability.textContent = ''; return; }
                if (f.leave.value <= f.arrive.value) {
                    availability.className = 'availability bad';
                    availability.textContent = 'Leave must be after Arrive.';
                    return;
                }
                availability.textContent = 'Checking spaces...';
                const full = [];
                try {
                    for (const day of days) {
                        const a = await Api.get('/api/reservations/availability?vehicleType=' + encodeURIComponent(vehicle.vehicleType)
                            + '&start=' + encodeURIComponent(UI.toInputValue(atTime(day, f.arrive.value)))
                            + '&end=' + encodeURIComponent(UI.toInputValue(atTime(day, f.leave.value))));
                        if (a.remaining === 0) full.push(dayShort(day));
                    }
                    if (full.length === 0) {
                        availability.textContent = days.length === 1
                            ? 'Space is free on that day.' + skippedNote()
                            : 'Space is free on all ' + days.length + ' days.' + skippedNote();
                    } else {
                        availability.className = 'availability bad';
                        availability.textContent = 'No space on: ' + full.join(', ') + '.';
                    }
                } catch (err) {
                    availability.className = 'availability bad';
                    availability.textContent = err.message;
                }
            }
            checkAvailability = check;
            form.elements.arrive.addEventListener('change', check);
            form.elements.leave.addEventListener('change', check);

            form.addEventListener('submit', async (event) => {
                event.preventDefault();
                clearErrors(form, box);
                doneBox.hidden = true;
                const days = openDays();
                const f = form.elements;
                if (days.length === 0) {
                    showErrors(form, box, 'Pick an open day on the calendar first.', {});
                    return;
                }
                if (!f.arrive.value || !f.leave.value || f.leave.value <= f.arrive.value) {
                    showErrors(form, box, 'Leave must be after Arrive.', {});
                    return;
                }
                const reasonNeeded = needsReason();
                if (reasonNeeded && !f.reason.value.trim()) {
                    showErrors(form, box, 'Some fields are invalid.',
                        {reason: 'Tell the parking office why you need to park at this time.'});
                    return;
                }
                const button = form.querySelector('button[type="submit"]');
                await busy(button, async () => {
                    const done = [];
                    const failed = [];
                    let waiting = 0;
                    // One reservation per day, so the one-per-day rule applies to each day separately.
                    for (const day of days) {
                        try {
                            const made = await Api.post('/api/reservations', {
                                start: UI.toInputValue(atTime(day, f.arrive.value)),
                                end: UI.toInputValue(atTime(day, f.leave.value)),
                                reason: reasonNeeded ? f.reason.value.trim() : null
                            });
                            if (made && made.status === 'PENDING') waiting++;
                            done.push(dayShort(day));
                        } catch (err) {
                            failed.push(dayShort(day) + ' (' + err.message + ')');
                        }
                    }
                    if (done.length) {
                        doneBox.textContent = waiting > 0
                            ? 'Sent ' + done.length + (done.length === 1 ? ' day' : ' days') + ' for approval: ' + done.join(', ')
                            + '. The parking office will approve them. Once a day is approved, show your plate at the gate during its times.' + skippedNote()
                            : 'Reserved ' + done.length + (done.length === 1 ? ' day' : ' days') + ': '
                            + done.join(', ') + '. Show your plate at the gate during these times.' + skippedNote();
                        doneBox.hidden = false;
                    }
                    if (failed.length) {
                        showErrors(form, box, 'Not reserved: ' + failed.join('; '), {});
                    } else {
                        cal.clear();
                        f.reason.value = '';
                    }
                    await loadList();
                    await check();
                });
            });
            return form;
        }

        let checkAvailability = function () { };

        async function loadList() {
            list.replaceChildren(el('h2', { class: 'section' }, 'My reservations'), loading());
            try {
                const items = await Api.get('/api/reservations/me');
                const rows = items.map((r) => [
                    UI.formatRange(r.start, r.end),
                    el('span', {}, badge(label('reservationStatus', r.status), RESERVATION_TONE[r.status]),
                        r.source === 'SCHEDULE' ? [' ', badge(label('reservationSource', r.source))] : '',
                        r.reviewNote ? el('br') : null,
                        r.reviewNote ? el('span', {class: 'soft'}, r.reviewNote) : null,
                        r.reason ? el('br') : null,
                        r.reason ? el('span', {class: 'soft'}, 'Reason: ' + r.reason) : null),
                    r.cancellable
                        ? el('button', { type: 'button', class: 'btn small quiet', onclick: (e) => cancel(r, e.currentTarget) }, 'Cancel')
                        : (r.status === 'ACTIVE' ? el('span', { class: 'soft' }, 'Too late to cancel') : '')
                ]);
                list.replaceChildren(
                    el('h2', { class: 'section' }, 'My reservations'),
                    table(['When', 'Status', ''], rows, 'No reservations yet.'));
            } catch (err) {
                list.replaceChildren(el('h2', { class: 'section' }, 'My reservations'), notice(err.message, 'error'));
            }
        }

        async function cancel(reservation, button) {
            if (!window.confirm('Cancel the reservation for ' + UI.formatRange(reservation.start, reservation.end) + '?')) return;
            await busy(button, async () => {
                try {
                    await Api.post('/api/reservations/' + reservation.id + '/cancel');
                    await loadList();
                    checkAvailability();
                } catch (err) {
                    window.alert(err.message);
                    await loadList();
                }
            });
        }

        async function loadSpaces() {
            try {
                spacesSlot.replaceChildren(spaceCards(await Api.get('/api/spaces')));
            } catch (err) {
                spacesSlot.replaceChildren(notice(err.message, 'error'));
            }
        }

        function spaceCards(items) {
            if (items.length === 0) return el('p', { class: 'empty' }, 'No parking spaces are set up yet.');
            return el('div', { class: 'bay-grid' }, items.map((t) => {
                const name = (t.area === 'FACULTY' ? label('area', t.area) + ': ' : '') + label('vehicleType', t.vehicleType);
                return el('div', { class: 'bay-card' },
                    UI.ring(t.inside, t.capacity, name),
                    el('strong', { class: 'bay-name' }, name),
                    el('p', { class: 'soft' }, t.available + ' free'));
            }));
        }

        init();
        loadSpaces();
        const timer = setInterval(loadSpaces, 10000); // refreshes only the spaces, not the form
        return () => clearInterval(timer);
    };

    /* =====================================================================
       Log book
       ===================================================================== */
    Pages.logbook = function (me, root) {
        root.append(el('h1', {}, 'Log book'));
        const body = el('div', {}, loading());
        root.append(body);

        Api.get('/api/logs/me?limit=100').then((items) => {
            const rows = items.map((l) => [
                UI.when(l.entryTime),
                l.exitTime ? UI.when(l.exitTime) : badge('Inside now', 'wait'),
                l.identifier || '',
                l.overstay ? badge('Stayed past reservation', 'bad') : ''
            ]);
            body.replaceChildren(table(['Entered', 'Left', 'Plate', 'Note'], rows,
                'No visits yet. Your entries and exits appear here after you drive in.'));
        }).catch((err) => body.replaceChildren(notice(err.message, 'error')));
    };

    /* =====================================================================
       Warnings and penalties
       ===================================================================== */
    Pages.myPenalties = function (me, root) {
        root.append(el('h1', {}, 'Warnings'));
        const body = el('div', {}, loading());
        root.append(body);

        Api.get('/api/users/me').then(async (user) => {
            const items = await Api.get('/api/penalties/me');
            const parts = [];
            if (user.registrationBanned) {
                parts.push(notice('You can no longer reserve parking because of repeated no-shows. Contact the parking office.', 'error'));
            } else if (user.suspendedUntil && new Date(user.suspendedUntil) > UI.now()) {
                parts.push(notice('Your reservations are suspended until ' + UI.formatDateTime(user.suspendedUntil) + '.', 'error'));
            } else if (user.warningCount > 0) {
                parts.push(notice('You have ' + user.warningCount + (user.warningCount === 1 ? ' warning.' : ' warnings.')
                    + ' Reserve only when you will come, and cancel early if your plans change.', 'caution'));
            } else {
                parts.push(notice('No warnings. You are in good standing.'));
            }
            const rows = items.map((p) => [
                UI.when(p.createdAt),
                badge(label('penaltyType', p.type), p.type === 'OVERSTAY' ? 'bad' : 'wait'),
                p.description
            ]);
            parts.push(table(['When', 'Type', 'Details'], rows, 'Nothing here. A warning appears when you do not show up for a reservation.'));
            body.replaceChildren(...parts);
        }).catch((err) => body.replaceChildren(notice(err.message, 'error')));
    };
})();
