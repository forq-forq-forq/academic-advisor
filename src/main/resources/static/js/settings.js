/* Settings Page Controller */
(function () {
    'use strict';

    document.addEventListener('DOMContentLoaded', () => {
        const themeCards = document.querySelectorAll('[data-theme-option]');
        themeCards.forEach(card => {
            card.addEventListener('click', () => {
                const target = card.getAttribute('data-theme-option');
                if (typeof window.setAdvisorTheme === 'function') {
                    window.setAdvisorTheme(target);
                    if (window.showToast) {
                        window.showToast('Theme switched to ' + (target === 'dark' ? 'Obsidian Dark' : 'Light') + ' mode.', 'info');
                    }
                }
            });
        });

        const goalInput = document.getElementById('settings-career-goal');
        const chips = document.querySelectorAll('#settings-career-presets .preset-chip');

        function syncPresetChips() {
            if (!goalInput) return;
            const current = goalInput.value.trim().toLowerCase();
            chips.forEach(chip => {
                const target = (chip.getAttribute('data-goal') || '').trim().toLowerCase();
                chip.classList.toggle('active', Boolean(current) && current === target);
            });
        }

        if (goalInput && chips.length > 0) {
            chips.forEach(chip => {
                chip.addEventListener('click', () => {
                    goalInput.value = chip.getAttribute('data-goal') || '';
                    syncPresetChips();
                    goalInput.focus();
                });
            });
            goalInput.addEventListener('input', syncPresetChips);
            syncPresetChips();
        }
    });
})();
