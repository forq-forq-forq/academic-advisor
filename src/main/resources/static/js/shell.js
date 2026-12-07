/* Academic Linear Shell: Sidebar, Theme Switcher, Cmd+K Command Palette, Toast & Confirm */
(function () {
    'use strict';

    const THEME_KEY = 'advisor_theme';
    const SIDEBAR_KEY = 'advisor_sidebar_collapsed';

    function applyTheme(theme) {
        const next = theme === 'dark' ? 'dark' : 'light';
        document.documentElement.setAttribute('data-theme', next);
        try {
            localStorage.setItem(THEME_KEY, next);
        } catch (e) {}
        updateThemeIndicators(next);
        document.dispatchEvent(new CustomEvent('advisor:theme-changed', { detail: { theme: next } }));
    }

    function updateThemeIndicators(theme) {
        const toggleBtn = document.getElementById('topbar-theme-toggle');
        if (toggleBtn) {
            toggleBtn.setAttribute('aria-label', theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme');
            toggleBtn.setAttribute('title', theme === 'dark' ? 'Switch to Light Mode' : 'Switch to Dark Mode');
            const sun = toggleBtn.querySelector('.icon-sun');
            const moon = toggleBtn.querySelector('.icon-moon');
            if (sun && moon) {
                sun.style.display = theme === 'dark' ? 'block' : 'none';
                moon.style.display = theme === 'dark' ? 'none' : 'block';
            }
        }
        document.querySelectorAll('[data-theme-option]').forEach(card => {
            card.classList.toggle('active', card.getAttribute('data-theme-option') === theme);
        });
    }

    window.setAdvisorTheme = applyTheme;

    window.showToast = function showToast(message, type) {
        if (!message) return;
        let container = document.getElementById('toast-container');
        if (!container) {
            container = document.createElement('div');
            container.id = 'toast-container';
            container.className = 'toast-container';
            document.body.appendChild(container);
        }
        const item = document.createElement('div');
        item.className = 'toast-item toast-' + (type || 'info');
        item.textContent = message;
        container.appendChild(item);

        setTimeout(() => {
            item.style.opacity = '0';
            item.style.transform = 'translateY(8px)';
            item.style.transition = 'opacity 180ms ease, transform 180ms ease';
            setTimeout(() => item.remove(), 200);
        }, 3200);
    };

    let activeConfirmCallback = null;

    window.confirmAction = function confirmAction(opts) {
        const backdrop = document.getElementById('confirm-modal');
        const titleEl = document.getElementById('confirm-modal-title');
        const msgEl = document.getElementById('confirm-modal-msg');
        const okBtn = document.getElementById('confirm-modal-ok');

        if (!backdrop || !titleEl || !msgEl || !okBtn) {
            if (opts && typeof opts.onConfirm === 'function') {
                opts.onConfirm();
            }
            return;
        }

        titleEl.textContent = (opts && opts.title) || 'Confirm Action';
        msgEl.textContent = (opts && opts.message) || 'Are you sure you want to proceed?';
        okBtn.textContent = (opts && opts.confirmLabel) || 'Confirm';
        okBtn.className = 'btn ' + (opts && opts.danger ? 'btn-danger-soft' : 'btn-brand');
        activeConfirmCallback = opts && opts.onConfirm ? opts.onConfirm : null;
        backdrop.classList.add('open');
        okBtn.focus();
    };

    function closeConfirmModal() {
        const backdrop = document.getElementById('confirm-modal');
        if (backdrop) backdrop.classList.remove('open');
        activeConfirmCallback = null;
    }

    // ── Command Palette (Cmd+K / Ctrl+K) ──
    const NAV_PAGES = [
        { title: 'Dashboard', subtitle: 'Bento academic overview & GPA trend', url: '/dashboard' },
        { title: 'Course Planner', subtitle: 'Semester cart, catalog & 8-semester roadmap', url: '/planner' },
        { title: 'GPA Planner', subtitle: 'Grade simulator & scholarship risk check', url: '/gpa' },
        { title: 'Transcript & Record', subtitle: 'Manage completed courses & grades', url: '/profile' },
        { title: 'Academic FAQ', subtitle: 'SDU regulations & policies', url: '/faq' },
        { title: 'Settings', subtitle: 'Theme appearance & career preferences', url: '/settings' }
    ];

    let cachedCatalog = null;
    let selectedCmdIndex = 0;

    async function loadCatalogForPalette() {
        if (cachedCatalog !== null) return cachedCatalog;
        try {
            const res = await fetch('/planner/catalog', { headers: { 'Accept': 'application/json' } });
            if (res.ok) {
                cachedCatalog = await res.json();
                return cachedCatalog;
            }
        } catch (e) {}
        cachedCatalog = [];
        return cachedCatalog;
    }

    function openCommandPalette() {
        const modal = document.getElementById('cmd-palette-modal');
        const input = document.getElementById('cmd-search-input');
        if (!modal || !input) return;
        modal.classList.add('open');
        input.value = '';
        selectedCmdIndex = 0;
        renderCommandResults('');
        input.focus();
        loadCatalogForPalette().then(() => {
            if (modal.classList.contains('open')) {
                renderCommandResults(input.value);
            }
        });
    }

    function closeCommandPalette() {
        const modal = document.getElementById('cmd-palette-modal');
        if (modal) modal.classList.remove('open');
    }

    function renderCommandResults(rawQuery) {
        const container = document.getElementById('cmd-results-list');
        if (!container) return;
        const q = (rawQuery || '').trim().toLowerCase();

        const matchingPages = NAV_PAGES.filter(p =>
            !q || p.title.toLowerCase().includes(q) || p.subtitle.toLowerCase().includes(q)
        );

        const matchingCourses = (cachedCatalog || []).filter(c =>
            q ? ((c.code || '').toLowerCase().includes(q) || (c.name || '').toLowerCase().includes(q)) : true
        ).slice(0, q ? 10 : 5);

        const QUICK_ACTIONS = [
            { title: 'Toggle Light / Dark Theme', subtitle: 'Switch workspace appearance', action: 'theme' },
            { title: 'Toggle AI Copilot (⌘J)', subtitle: 'Open Chat, Syllabus PDF, or Job Match', action: 'copilot' }
        ].filter(a => !q || a.title.toLowerCase().includes(q) || a.subtitle.toLowerCase().includes(q));

        let html = '';
        if (QUICK_ACTIONS.length > 0) {
            html += '<div class="cmd-group-title">Quick Actions</div>';
            QUICK_ACTIONS.forEach(a => {
                html += `<button type="button" class="cmd-item" data-cmd-action="${a.action}">
                    <span class="cmd-item-left"><strong>${window.escapeHtml(a.title)}</strong></span>
                    <span class="cmd-item-meta">${window.escapeHtml(a.subtitle)}</span>
                </button>`;
            });
        }
        if (matchingPages.length > 0) {
            html += '<div class="cmd-group-title">Pages</div>';
            matchingPages.forEach(p => {
                html += `<button type="button" class="cmd-item" data-url="${window.escapeHtml(p.url)}">
                    <span class="cmd-item-left"><strong>${window.escapeHtml(p.title)}</strong></span>
                    <span class="cmd-item-meta">${window.escapeHtml(p.subtitle)}</span>
                </button>`;
            });
        }

        if (matchingCourses.length > 0) {
            html += '<div class="cmd-group-title">Courses</div>';
            matchingCourses.forEach(c => {
                html += `<button type="button" class="cmd-item" data-course-id="${c.id}">
                    <span class="cmd-item-left">
                        <span class="cmd-item-code">${window.escapeHtml(c.code)}</span>
                        <span>${window.escapeHtml(c.name)}</span>
                    </span>
                    <span class="cmd-item-meta">${c.credits} ECTS</span>
                </button>`;
            });
        }

        if (!html) {
            html = '<div class="cmd-empty">No matching pages or courses found.</div>';
        }

        container.innerHTML = html;
        const items = container.querySelectorAll('.cmd-item');
        selectedCmdIndex = 0;
        if (items.length > 0) items[0].classList.add('selected');

        items.forEach(item => {
            item.addEventListener('click', () => activateCommandItem(item));
        });
    }

    function activateCommandItem(item) {
        if (!item) return;
        const cmdAction = item.getAttribute('data-cmd-action');
        const url = item.getAttribute('data-url');
        const courseId = item.getAttribute('data-course-id');
        closeCommandPalette();
        if (cmdAction === 'theme') {
            const cur = document.documentElement.getAttribute('data-theme') || 'light';
            applyTheme(cur === 'dark' ? 'light' : 'dark');
            return;
        }
        if (cmdAction === 'copilot') {
            if (typeof window.toggleAdvisorCopilot === 'function') window.toggleAdvisorCopilot();
            return;
        }
        if (url) {
            window.location.href = url;
        } else if (courseId) {
            if (typeof window.openCourseDetailModal === 'function') {
                window.openCourseDetailModal(courseId);
            } else {
                window.location.href = '/planner?course=' + encodeURIComponent(courseId);
            }
        }
    }

    document.addEventListener('DOMContentLoaded', () => {
        const currentTheme = document.documentElement.getAttribute('data-theme') || 'light';
        updateThemeIndicators(currentTheme);

        // Restore desktop sidebar collapsed state
        try {
            if (localStorage.getItem(SIDEBAR_KEY) === '1') {
                document.body.classList.add('sidebar-collapsed');
            }
        } catch (e) {}

        const collapseBtn = document.getElementById('sidebar-collapse-btn');
        if (collapseBtn) {
            collapseBtn.addEventListener('click', () => {
                const collapsed = document.body.classList.toggle('sidebar-collapsed');
                try {
                    localStorage.setItem(SIDEBAR_KEY, collapsed ? '1' : '0');
                } catch (e) {}
            });
        }

        // Mobile drawer
        const sidebar = document.getElementById('app-sidebar');
        const backdrop = document.getElementById('sidebar-backdrop');
        const mobileBtn = document.getElementById('mobile-menu-btn');

        function setMobileMenu(open) {
            if (sidebar) sidebar.classList.toggle('mobile-open', open);
            if (backdrop) backdrop.classList.toggle('open', open);
        }

        if (mobileBtn) mobileBtn.addEventListener('click', () => setMobileMenu(true));
        if (backdrop) backdrop.addEventListener('click', () => setMobileMenu(false));

        // Topbar theme toggle
        const themeBtn = document.getElementById('topbar-theme-toggle');
        if (themeBtn) {
            themeBtn.addEventListener('click', () => {
                const cur = document.documentElement.getAttribute('data-theme') || 'light';
                applyTheme(cur === 'dark' ? 'light' : 'dark');
            });
        }

        // Topbar Copilot trigger
        const topbarAiBtn = document.getElementById('topbar-copilot-btn');
        if (topbarAiBtn) {
            topbarAiBtn.addEventListener('click', () => {
                if (typeof window.toggleAdvisorCopilot === 'function') {
                    window.toggleAdvisorCopilot();
                } else {
                    const fab = document.getElementById('copilot-fab');
                    if (fab) fab.click();
                }
            });
        }

        // Command palette triggers
        const cmdTrigger = document.getElementById('cmd-k-trigger');
        if (cmdTrigger) cmdTrigger.addEventListener('click', openCommandPalette);

        const cmdBackdrop = document.getElementById('cmd-palette-modal');
        if (cmdBackdrop) {
            cmdBackdrop.addEventListener('click', (e) => {
                if (e.target === cmdBackdrop) closeCommandPalette();
            });
        }

        const cmdInput = document.getElementById('cmd-search-input');
        if (cmdInput) {
            cmdInput.addEventListener('input', () => renderCommandResults(cmdInput.value));
            cmdInput.addEventListener('keydown', (e) => {
                const items = Array.from(document.querySelectorAll('#cmd-results-list .cmd-item'));
                if (e.key === 'ArrowDown' && items.length > 0) {
                    e.preventDefault();
                    items[selectedCmdIndex]?.classList.remove('selected');
                    selectedCmdIndex = (selectedCmdIndex + 1) % items.length;
                    items[selectedCmdIndex].classList.add('selected');
                    items[selectedCmdIndex].scrollIntoView({ block: 'nearest' });
                } else if (e.key === 'ArrowUp' && items.length > 0) {
                    e.preventDefault();
                    items[selectedCmdIndex]?.classList.remove('selected');
                    selectedCmdIndex = (selectedCmdIndex - 1 + items.length) % items.length;
                    items[selectedCmdIndex].classList.add('selected');
                    items[selectedCmdIndex].scrollIntoView({ block: 'nearest' });
                } else if (e.key === 'Enter' && items.length > 0) {
                    e.preventDefault();
                    activateCommandItem(items[selectedCmdIndex]);
                }
            });
        }

        // Global keyboard shortcuts (Cmd/Ctrl+K, Cmd/Ctrl+J, Escape)
        document.addEventListener('keydown', (e) => {
            if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
                e.preventDefault();
                const modal = document.getElementById('cmd-palette-modal');
                if (modal && modal.classList.contains('open')) {
                    closeCommandPalette();
                } else {
                    openCommandPalette();
                }
            } else if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'j') {
                e.preventDefault();
                if (typeof window.toggleAdvisorCopilot === 'function') {
                    window.toggleAdvisorCopilot();
                }
            } else if (e.key === 'Escape') {
                closeCommandPalette();
                closeConfirmModal();
                setMobileMenu(false);
            }
        });

        // Confirmation modal controls
        const confirmBackdrop = document.getElementById('confirm-modal');
        const confirmCancel = document.getElementById('confirm-modal-cancel');
        const confirmOk = document.getElementById('confirm-modal-ok');

        if (confirmCancel) confirmCancel.addEventListener('click', closeConfirmModal);
        if (confirmBackdrop) {
            confirmBackdrop.addEventListener('click', (e) => {
                if (e.target === confirmBackdrop) closeConfirmModal();
            });
        }
        if (confirmOk) {
            confirmOk.addEventListener('click', () => {
                const cb = activeConfirmCallback;
                closeConfirmModal();
                if (typeof cb === 'function') cb();
            });
        }

        // Declarative form confirmation (data-confirm="...")
        document.addEventListener('submit', (e) => {
            const form = e.target;
            if (!form || !form.getAttribute) return;
            const confirmMsg = form.getAttribute('data-confirm');
            if (confirmMsg && form.dataset.confirmed !== 'true') {
                e.preventDefault();
                window.confirmAction({
                    title: form.getAttribute('data-confirm-title') || 'Confirm Action',
                    message: confirmMsg,
                    confirmLabel: form.getAttribute('data-confirm-ok') || 'Confirm',
                    danger: form.getAttribute('data-confirm-danger') !== 'false',
                    onConfirm: () => {
                        form.dataset.confirmed = 'true';
                        form.submit();
                    }
                });
            }
        });
    });
})();
