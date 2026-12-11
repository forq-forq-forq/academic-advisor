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

        // Global keyboard shortcuts (Cmd/Ctrl+J, Escape)
        document.addEventListener('keydown', (e) => {
            if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'j') {
                e.preventDefault();
                if (typeof window.toggleAdvisorCopilot === 'function') {
                    window.toggleAdvisorCopilot();
                }
            } else if (e.key === 'Escape') {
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
