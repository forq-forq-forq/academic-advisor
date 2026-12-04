/* SDU Academic Advisor Tailwind design tokens and runtime theme manifest (T-08) */
(function () {
    'use strict';

    const advisorTheme = {
        theme: {
            extend: {
                colors: {
                    sdu: {
                        bg: '#FAFAFB',
                        primary: '#1E40AF',
                        primaryDark: '#1E3A8A',
                        surface: '#FFFFFF',
                        slate: '#0F172A',
                        muted: '#64748B',
                        aiStart: '#4F46E5',
                        aiEnd: '#7C3AED'
                    }
                },
                fontFamily: {
                    sans: ['Inter', '-apple-system', 'BlinkMacSystemFont', 'Segoe UI', 'system-ui', 'sans-serif'],
                    mono: ['JetBrains Mono', 'ui-monospace', 'SFMono-Regular', 'monospace']
                },
                borderRadius: {
                    card: '0.875rem'
                }
            }
        }
    };

    window.advisorTailwindTheme = advisorTheme;
    if (typeof window.tailwind === 'object' && window.tailwind !== null) {
        window.tailwind.config = advisorTheme;
    }
})();
