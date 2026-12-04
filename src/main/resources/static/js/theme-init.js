/* Synchronous theme bootstrapper to prevent Light/Dark FOUC (US-37) */
(function () {
    'use strict';
    try {
        var saved = localStorage.getItem('advisor_theme');
        var theme = (saved === 'dark' || saved === 'light') ? saved : 'light';
        document.documentElement.setAttribute('data-theme', theme);
    } catch (e) {
        document.documentElement.setAttribute('data-theme', 'light');
    }
})();
