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
        const padR = 26;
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
            const fillColor = pt.p.projected ? 'var(--ai-text)' : 'var(--brand)';
            const label = pt.p.semester || '';
            const shortLabel = pt.p.projected
                ? 'Projected'
                : label.replace('Spring ', 'Sp ').replace('Fall ', 'Fa ').replace('Summer ', 'Su ');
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
            <span class="legend-item"><span class="legend-dot" style="background: var(--brand);"></span>Actual Cumulative</span>
            ${hasProjected ? '<span class="legend-item"><span class="legend-dot" style="background: var(--ai-text);"></span>Projected (Simulator)</span>' : ''}
            <span class="legend-item"><span class="legend-dash" style="border-color: var(--gold);"></span>3.00 Scholarship min</span>
            <span class="legend-item"><span class="legend-dash" style="border-color: var(--danger);"></span>2.00 Probation limit</span>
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

        // Dashboard Pass Course Modal
        const passModal = document.getElementById('dash-pass-modal');
        const passCourseIdInput = document.getElementById('dash-pass-course-id');
        const passTitle = document.getElementById('dash-pass-title');
        const passSubmit = document.getElementById('dash-pass-submit');
        const closePassModal = () => { if (passModal) passModal.style.display = 'none'; };

        document.querySelectorAll('.dash-pass-btn').forEach(btn => {
            btn.addEventListener('click', () => {
                if (!passModal) return;
                const cid = btn.getAttribute('data-course-id');
                const code = btn.getAttribute('data-course-code') || '';
                const name = btn.getAttribute('data-course-name') || '';
                if (passCourseIdInput) passCourseIdInput.value = cid || '';
                if (passTitle) passTitle.textContent = (code ? code + ' — ' : '') + (name || 'Pass Course');
                passModal.style.display = 'flex';
            });
        });

        document.getElementById('dash-pass-close')?.addEventListener('click', closePassModal);
        document.getElementById('dash-pass-cancel')?.addEventListener('click', closePassModal);
        passModal?.addEventListener('click', (e) => { if (e.target === passModal) closePassModal(); });

        if (passSubmit) {
            passSubmit.addEventListener('click', () => {
                const courseId = passCourseIdInput?.value;
                const letterGrade = document.getElementById('dash-pass-grade')?.value || 'A';
                const semesterTaken = document.getElementById('dash-pass-semester')?.value || 'Fall 2026';
                if (!courseId) return;
                passSubmit.disabled = true;

                const body = new URLSearchParams({ courseId, letterGrade, semesterTaken });
                fetch('/planner/enrolled/pass', {
                    method: 'POST',
                    headers: Object.assign(
                        { 'Accept': 'application/json', 'Content-Type': 'application/x-www-form-urlencoded' },
                        window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
                    ),
                    body: body.toString()
                })
                    .then(async res => {
                        if (res.status === 401) { window.location.href = '/login'; return null; }
                        return res.json().then(d => ({ ok: res.ok, d }));
                    })
                    .then(payload => {
                        if (!payload) return;
                        if (!payload.ok) {
                            if (window.showToast) window.showToast(payload.d.error || 'Could not save grade.', 'error');
                            return;
                        }
                        closePassModal();
                        if (window.showToast) window.showToast(payload.d.message || 'Course completed!', 'success');
                        setTimeout(() => window.location.reload(), 400);
                    })
                    .catch(() => {
                        if (window.showToast) window.showToast('Network error while recording completion.', 'error');
                    })
                    .finally(() => { passSubmit.disabled = false; });
            });
        }

        // Dashboard Complete Full Semester Modal
        const semModal = document.getElementById('dash-complete-sem-modal');
        const semList = document.getElementById('dash-complete-sem-list');
        const semBtn = document.getElementById('dash-btn-complete-semester');
        const semSubmit = document.getElementById('dash-complete-sem-submit');
        const closeSemModal = () => { if (semModal) semModal.style.display = 'none'; };

        if (semBtn && semModal && semList) {
            semBtn.addEventListener('click', () => {
                const items = Array.from(document.querySelectorAll('#enrolled-courses-list .enrolled-item'));
                if (items.length === 0) return;
                const gradeOpts = ['A', 'A-', 'B+', 'B', 'B-', 'C+', 'C', 'C-', 'D+', 'D', 'P', 'FX', 'F']
                    .map(g => `<option value="${g}">${g}</option>`).join('');
                semList.innerHTML = items.map(li => {
                    const cid = li.getAttribute('data-course-id') || '';
                    const code = li.getAttribute('data-course-code') || '';
                    const name = li.getAttribute('data-course-name') || '';
                    return `<div class="dash-complete-sem-row">
                        <div class="dash-complete-sem-info">
                            <strong class="enrolled-course-code mono">${window.escapeHtml(code)}</strong>
                            <span class="enrolled-course-name">${window.escapeHtml(name)}</span>
                        </div>
                        <select class="form-control dash-select dash-complete-sem-grade" data-course-id="${window.escapeHtml(cid)}">${gradeOpts}</select>
                    </div>`;
                }).join('');
                semModal.style.display = 'flex';
            });
        }

        document.getElementById('dash-complete-sem-close')?.addEventListener('click', closeSemModal);
        document.getElementById('dash-complete-sem-cancel')?.addEventListener('click', closeSemModal);
        semModal?.addEventListener('click', (e) => { if (e.target === semModal) closeSemModal(); });

        if (semSubmit) {
            semSubmit.addEventListener('click', () => {
                const semesterTaken = document.getElementById('dash-complete-sem-term')?.value || 'Fall 2026';
                const grades = {};
                document.querySelectorAll('#dash-complete-sem-list .dash-complete-sem-grade').forEach(sel => {
                    const cid = sel.getAttribute('data-course-id');
                    if (cid) grades[cid] = sel.value || 'A';
                });
                semSubmit.disabled = true;
                const body = new URLSearchParams({ semesterTaken, gradesJson: JSON.stringify(grades) });
                fetch('/planner/enrolled/complete-semester', {
                    method: 'POST',
                    headers: Object.assign(
                        { 'Accept': 'application/json', 'Content-Type': 'application/x-www-form-urlencoded' },
                        window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
                    ),
                    body: body.toString()
                })
                    .then(async res => {
                        if (res.status === 401) { window.location.href = '/login'; return null; }
                        return res.json().then(d => ({ ok: res.ok, d }));
                    })
                    .then(payload => {
                        if (!payload) return;
                        if (!payload.ok) {
                            if (window.showToast) window.showToast(payload.d.error || 'Could not complete semester.', 'error');
                            return;
                        }
                        closeSemModal();
                        if (window.showToast) window.showToast(payload.d.message || 'Semester completed!', 'success');
                        setTimeout(() => window.location.reload(), 400);
                    })
                    .catch(() => {
                        if (window.showToast) window.showToast('Network error while completing semester.', 'error');
                    })
                    .finally(() => { semSubmit.disabled = false; });
            });
        }
    });
})();
