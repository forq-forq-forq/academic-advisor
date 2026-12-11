/* Shared frontend helpers + Apple Liquid Glass interactions */
(function () {
    'use strict';

    window.advisorCsrfHeaders = function advisorCsrfHeaders(extraHeaders) {
        const headers = Object.assign({}, extraHeaders || {});
        const tokenMeta = document.querySelector('meta[name="_csrf"]');
        const headerMeta = document.querySelector('meta[name="_csrf_header"]');
        if (tokenMeta && headerMeta) {
            const token = tokenMeta.getAttribute('content');
            const headerName = headerMeta.getAttribute('content');
            if (token && headerName) {
                headers[headerName] = token;
            }
        }
        return headers;
    };

    window.escapeHtml = function escapeHtml(str) {
        if (str === null || str === undefined) return '';
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#039;');
    };

    window.animateCountUp = function animateCountUp(el, targetVal, decimals) {
        if (!el || Number.isNaN(targetVal)) return;
        if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
            el.textContent = decimals > 0 ? Number(targetVal).toFixed(decimals) : String(Math.round(targetVal));
            return;
        }
        const duration = 520;
        const start = performance.now();
        const startVal = 0;

        function tick(now) {
            const progress = Math.min(1, (now - start) / duration);
            const eased = 1 - Math.pow(1 - progress, 3);
            const current = startVal + (targetVal - startVal) * eased;
            el.textContent = decimals > 0 ? current.toFixed(decimals) : String(Math.round(current));
            if (progress < 1) {
                requestAnimationFrame(tick);
            }
        }
        requestAnimationFrame(tick);
    };

    window.initSegmentedControls = function initSegmentedControls() {
        document.querySelectorAll('.segmented-control').forEach(group => {
            const thumb = group.querySelector('.segmented-thumb');
            const active = group.querySelector('.segmented-btn.active') || group.querySelector('.segmented-btn');
            if (!thumb || !active) return;

            function positionThumb(btn) {
                if (!btn || btn.offsetWidth === 0) return;
                thumb.style.width = btn.offsetWidth + 'px';
                thumb.style.transform = 'translateX(' + (btn.offsetLeft - 3) + 'px)';
            }

            positionThumb(active);
            group.querySelectorAll('.segmented-btn').forEach(btn => {
                btn.addEventListener('click', () => {
                    group.querySelectorAll('.segmented-btn').forEach(b => b.classList.remove('active'));
                    btn.classList.add('active');
                    positionThumb(btn);
                });
            });
            window.addEventListener('resize', () => {
                const cur = group.querySelector('.segmented-btn.active');
                if (cur) positionThumb(cur);
            });
        });
    };

    document.addEventListener('DOMContentLoaded', () => {
        // Subtle ambient light following cursor over cards
        document.addEventListener('pointermove', (e) => {
            const card = e.target.closest && e.target.closest('.bento-card, .panel, .linear-card');
            if (!card) return;
            const rect = card.getBoundingClientRect();
            card.style.setProperty('--mx', (e.clientX - rect.left) + 'px');
            card.style.setProperty('--my', (e.clientY - rect.top) + 'px');
        }, { passive: true });

        // Count-up KPI values marked with data-countup
        document.querySelectorAll('[data-countup]').forEach(el => {
            const raw = parseFloat(el.getAttribute('data-countup'));
            const dec = parseInt(el.getAttribute('data-decimals') || '0', 10);
            if (!Number.isNaN(raw)) {
                window.animateCountUp(el, raw, dec);
            }
        });

        window.initSegmentedControls();

        // Theme switcher on auth pages (login, register, forgot/reset password)
        const authThemeBtn = document.getElementById('theme-toggle-btn');
        if (authThemeBtn) {
            const SUN_ICON = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>';
            const MOON_ICON = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>';

            function syncAuthThemeButton(theme) {
                const isDark = theme === 'dark';
                authThemeBtn.innerHTML = isDark ? SUN_ICON : MOON_ICON;
                authThemeBtn.setAttribute('aria-label', isDark ? 'Switch to light theme' : 'Switch to dark theme');
                authThemeBtn.setAttribute('title', isDark ? 'Switch to Light Mode' : 'Switch to Dark Mode');
            }

            const initialTheme = document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light';
            syncAuthThemeButton(initialTheme);

            authThemeBtn.addEventListener('click', () => {
                const current = document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light';
                const next = current === 'dark' ? 'light' : 'dark';
                document.documentElement.setAttribute('data-theme', next);
                try {
                    localStorage.setItem('advisor_theme', next);
                } catch (e) {}
                syncAuthThemeButton(next);
                document.dispatchEvent(new CustomEvent('advisor:theme-changed', { detail: { theme: next } }));
            });
        }
    });
})();
