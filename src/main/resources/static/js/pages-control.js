/*
 * Super admin: Control center.
 * The daily work in one place, with a grouped list on the left like a settings screen:
 *   Review    Approvals        (cards, vehicles, department changes)
 *   People    All people       (one record per person)
 *   Activity  Gate activity    (entries and exits, refused entries, the CSV download)
 * The address is #control/<section>, so a link can open one section directly. Admin settings is a separate page.
 * Each section is an ordinary page function that draws itself into the panel.
 */
(function () {
    'use strict';

    const { el } = UI;
    const Pages = (window.Pages = window.Pages || {});

    const SECTIONS = [
        { group: 'Review', id: 'approvals', label: 'Approvals', render: () => Pages.approvals },
        { group: 'People', id: 'people', label: 'All people', render: () => Pages.people },
        { group: 'Activity', id: 'activity', label: 'Gate activity', render: () => Pages.activity }
    ];

    Pages.controlCenter = function (me, root) {
        const wanted = window.location.hash.replace('#', '').split('/')[1];
        const current = SECTIONS.find((s) => s.id === wanted) || SECTIONS[0];

        const search = el('input', { type: 'search', class: 'settings-search', placeholder: 'Search…', 'aria-label': 'Search sections' });
        const nav = el('nav', { class: 'settings-nav', 'aria-label': 'Control center sections' });
        const panel = el('div', { class: 'settings-content control-panel' });
        root.append(el('div', { class: 'settings-layout' }, el('div', { class: 'settings-side' }, search, nav), panel));

        const links = [];
        let lastGroup = null;
        SECTIONS.forEach((s) => {
            const heading = s.group !== lastGroup ? el('div', { class: 'control-group' }, s.group) : null;
            lastGroup = s.group;
            const link = el('a', { href: '#control/' + s.id, class: 'settings-nav-link' + (s === current ? ' on' : '') }, s.label);
            if (s === current) link.setAttribute('aria-current', 'page');
            if (s.id === 'approvals') {
                const count = el('span', { class: 'badge wait nav-count', hidden: true });
                link.append(count);
                const paint = () => {
                    const total = window.__approvalTotal || 0;
                    count.textContent = String(total);
                    count.hidden = total === 0;
                };
                paint();
                window.addEventListener('approvals-count', paint);
                s.stop = () => window.removeEventListener('approvals-count', paint);
            }
            nav.append(...[heading, link].filter(Boolean));
            links.push({ s, heading, link });
        });

        search.addEventListener('input', () => {
            const q = search.value.trim().toLowerCase();
            const groupHasMatch = {};
            links.forEach(({ s, link }) => {
                const show = !q || s.label.toLowerCase().includes(q) || s.group.toLowerCase().includes(q);
                link.hidden = !show;
                if (show) groupHasMatch[s.group] = true;
            });
            links.forEach(({ s, heading }) => { if (heading) heading.hidden = !groupHasMatch[s.group]; });
        });

        // Draw the chosen section. Its own title (h1) is the title of the panel.
        const result = current.render()(me, panel);

        return () => {
            SECTIONS.forEach((s) => { if (s.stop) s.stop(); });
            if (typeof result === 'function') result();
        };
    };
})();
