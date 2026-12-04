/* Dashboard Bento Interactions & GPA Trajectory SVG Renderer */
(function () {
    'use strict';

    window.renderGpaTrendChart = function renderGpaTrendChart(containerId, points) {
        const container = document.getElementById(containerId);
        if (!container) return;

        if (!Array.isArray(points) || points.length === 0) {
            container.innerHTML = '<div class="gpa-chart-empty">Record graded courses on your Transcript to visualize your semester GPA trajectory.</div>';
            return;
        }

        const w = 420;
        const h = 190;
        const padL = 34;
        const padR = 16;
        const padT = 18;
        const padB = 34;
        const plotW = w - padL - padR;
        const plotH = h - padT - padB;

        const minY = 1.0;
        const maxY = 4.0;
        const yFor = (gpa) => {
            const clamped = Math.max(minY, Math.min(maxY, Number(gpa) || 0));
            return padT + ((maxY - clamped) / (maxY - minY)) * plotH;
        };
        const xFor = (idx) => {
            if (points.length === 1) return padL + plotW / 2;
            return padL + (idx / (points.length - 1)) * plotW;
        };

        const y3 = yFor(3.0);
        const y2 = yFor(2.0);
        const y4 = yFor(4.0);

        const cumCoords = points.map((p, i) => ({ x: xFor(i), y: yFor(p.cumulativeGpa), p }));
        const linePath = cumCoords.map((pt, i) => (i === 0 ? 'M' : 'L') + pt.x.toFixed(1) + ' ' + pt.y.toFixed(1)).join(' ');
        const areaPath = cumCoords.length > 1
            ? linePath + ` L ${cumCoords[cumCoords.length - 1].x.toFixed(1)} ${(padT + plotH).toFixed(1)} L ${cumCoords[0].x.toFixed(1)} ${(padT + plotH).toFixed(1)} Z`
            : '';

        const gradId = containerId + '-area-grad';

        let svg = `<svg class="gpa-chart-svg" viewBox="0 0 ${w} ${h}" role="img" aria-label="GPA trajectory chart">
            <defs>
                <linearGradient id="${gradId}" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stop-color="var(--brand)" stop-opacity="0.28"/>
                    <stop offset="100%" stop-color="var(--brand)" stop-opacity="0.02"/>
                </linearGradient>
            </defs>
            <line x1="${padL}" y1="${y4.toFixed(1)}" x2="${w - padR}" y2="${y4.toFixed(1)}" stroke="var(--border-hairline)" stroke-width="1"/>
            <text x="4" y="${(y4 + 3).toFixed(1)}" fill="var(--text-muted)" font-size="10" font-family="var(--font-mono)">4.0</text>

            <line x1="${padL}" y1="${y3.toFixed(1)}" x2="${w - padR}" y2="${y3.toFixed(1)}" stroke="var(--gold)" stroke-width="1" stroke-dasharray="4 3" opacity="0.75"/>
            <text x="4" y="${(y3 + 3).toFixed(1)}" fill="var(--gold)" font-size="10" font-family="var(--font-mono)">3.0</text>

            <line x1="${padL}" y1="${y2.toFixed(1)}" x2="${w - padR}" y2="${y2.toFixed(1)}" stroke="var(--danger)" stroke-width="1" stroke-dasharray="4 3" opacity="0.6"/>
            <text x="4" y="${(y2 + 3).toFixed(1)}" fill="var(--danger)" font-size="10" font-family="var(--font-mono)">2.0</text>`;

        if (areaPath) {
            svg += `<path d="${areaPath}" fill="url(#${gradId})"/>`;
        }
        if (cumCoords.length > 1) {
            svg += `<path d="${linePath}" fill="none" stroke="var(--brand)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>`;
        }

        cumCoords.forEach((pt) => {
            const fillColor = pt.p.projected ? '#6366F1' : 'var(--brand)';
            const label = pt.p.semester || '';
            const shortLabel = label.replace('Spring ', 'Sp ').replace('Fall ', 'Fa ').replace('Summer ', 'Su ');
            const cumStr = Number(pt.p.cumulativeGpa).toFixed(2);
            const termStr = Number(pt.p.semesterGpa).toFixed(2);

            svg += `<g>
                <title>${window.escapeHtml(label)}: Term ${termStr} | Cumulative ${cumStr} (${pt.p.credits} ECTS)</title>
                <circle cx="${pt.x.toFixed(1)}" cy="${pt.y.toFixed(1)}" r="5" fill="var(--bg-surface)" stroke="${fillColor}" stroke-width="2.5"/>
                <text x="${pt.x.toFixed(1)}" y="${(pt.y - 10).toFixed(1)}" text-anchor="middle" fill="${fillColor}" font-size="10.5" font-weight="700" font-family="var(--font-mono)">${cumStr}</text>
                <text x="${pt.x.toFixed(1)}" y="${(h - 8).toFixed(1)}" text-anchor="middle" fill="var(--text-muted)" font-size="10">${window.escapeHtml(shortLabel)}</text>
            </g>`;
        });

        svg += '</svg>';

        const hasProjected = points.some(p => p.projected);
        const legend = `<div class="chart-legend">
            <span class="legend-item"><span class="legend-dot" style="background: var(--brand);"></span>Cumulative GPA</span>
            ${hasProjected ? '<span class="legend-item"><span class="legend-dot" style="background: #6366F1;"></span>Simulated Term</span>' : ''}
            <span class="legend-item"><span class="legend-dot" style="background: var(--gold);"></span>3.00 Scholarship</span>
            <span class="legend-item"><span class="legend-dot" style="background: var(--danger);"></span>2.00 Probation</span>
        </div>`;

        container.innerHTML = svg + legend;
    };

    document.addEventListener('DOMContentLoaded', () => {
        const host = document.getElementById('dashboard-gpa-chart');
        if (host) {
            try {
                const raw = host.getAttribute('data-gpa-trend') || '[]';
                const points = JSON.parse(raw);
                window.renderGpaTrendChart('dashboard-gpa-chart', points);
            } catch (e) {
                window.renderGpaTrendChart('dashboard-gpa-chart', []);
            }
        }

        const aiPlanBtn = document.getElementById('dash-ai-plan-btn');
        if (aiPlanBtn) {
            aiPlanBtn.addEventListener('click', () => {
                if (typeof window.openCopilotWithPrompt === 'function') {
                    window.openCopilotWithPrompt('Build my next semester', true);
                }
            });
        }
    });
})();
