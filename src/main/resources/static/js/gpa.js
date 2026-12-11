/* GPA Simulator Logic + Live Trajectory Chart + Copilot Runtime Context */
function applyPresetGrades(grade) {
    document.querySelectorAll('.gpa-grade-select').forEach(sel => {
        sel.value = grade;
    });
    runGpaSimulation();
}

function runGpaSimulation() {
    const errorBox = document.getElementById('gpa-error-alert');
    if (errorBox) {
        errorBox.style.display = 'none';
        errorBox.textContent = '';
    }

    const params = new URLSearchParams();
    document.querySelectorAll('.gpa-grade-select').forEach(sel => {
        const courseId = sel.getAttribute('data-course-id');
        if (courseId) {
            params.append('grade_' + courseId, sel.value);
        }
    });

    fetch('/gpa/simulate', {
        method: 'POST',
        headers: Object.assign(
            {
                'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8',
                'Accept': 'application/json'
            },
            window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
        ),
        body: params.toString()
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                if (errorBox) {
                    errorBox.textContent = data.error || 'Unable to simulate GPA.';
                    errorBox.style.display = 'block';
                }
                return null;
            }
            return data;
        })
        .then(result => {
            if (result) {
                renderGpaSimulation(result);
            }
        })
        .catch(() => {
            if (errorBox) {
                errorBox.textContent = 'Network error while recalculating projected GPA.';
                errorBox.style.display = 'block';
            }
        });
}

function renderGpaSimulation(result) {
    const currentEl = document.getElementById('current-gpa-value');
    const semesterEl = document.getElementById('semester-gpa-value');
    const projectedEl = document.getElementById('projected-gpa-value');
    const deltaEl = document.getElementById('gpa-delta-value');
    const standingEl = document.getElementById('projected-standing-badge');

    if (currentEl) currentEl.textContent = result.formattedCurrentGpa || 'N/A';
    if (semesterEl) semesterEl.textContent = result.formattedSemesterGpa || 'N/A';
    if (projectedEl) projectedEl.textContent = result.formattedProjectedGpa || 'N/A';
    if (deltaEl) deltaEl.textContent = result.formattedGpaDelta || '0.00';
    if (standingEl) standingEl.textContent = result.projectedStandingLabel || '';

    const projectedCard = document.getElementById('projected-gpa-card');
    if (projectedCard) {
        const deltaNum = Number(result.gpaDelta || 0);
        projectedCard.classList.remove('gpa-trend-up', 'gpa-trend-down', 'gpa-trend-same');
        if (deltaNum > 0.0001) {
            projectedCard.classList.add('gpa-trend-up');
        } else if (deltaNum < -0.0001) {
            projectedCard.classList.add('gpa-trend-down');
        } else {
            projectedCard.classList.add('gpa-trend-same');
        }
    }

    const probationBox = document.getElementById('gpa-probation-warning');
    const probationMsg = document.getElementById('gpa-probation-msg');
    if (probationBox) {
        probationBox.style.display = result.academicProbationRisk ? 'flex' : 'none';
        if (probationMsg && result.probationWarningMessage) {
            probationMsg.textContent = result.probationWarningMessage;
        }
    }

    const scholarshipBox = document.getElementById('gpa-scholarship-warning');
    const scholarshipMsg = document.getElementById('gpa-scholarship-msg');
    if (scholarshipBox) {
        scholarshipBox.style.display = result.belowScholarshipThreshold ? 'flex' : 'none';
        if (scholarshipMsg && result.scholarshipWarningMessage) {
            scholarshipMsg.textContent = result.scholarshipWarningMessage;
        }
    }

    const safeBox = document.getElementById('gpa-safe-banner');
    if (safeBox) {
        safeBox.style.display = result.riskLevel === 'SAFE' ? 'flex' : 'none';
    }

    if (Array.isArray(result.items)) {
        result.items.forEach(item => {
            const cell = document.getElementById('points-cell-' + item.courseId);
            if (cell) {
                cell.textContent = Number(item.gradePoints || 0).toFixed(2);
            }
        });
    }

    if (Array.isArray(result.gpaTrend) && typeof window.renderGpaTrendChart === 'function') {
        window.renderGpaTrendChart('gpa-trend-chart', result.gpaTrend);
    }
}

document.addEventListener('DOMContentLoaded', () => {
    const chartHost = document.getElementById('gpa-trend-chart');
    if (chartHost && typeof window.renderGpaTrendChart === 'function') {
        try {
            const raw = chartHost.getAttribute('data-gpa-trend') || '[]';
            window.renderGpaTrendChart('gpa-trend-chart', JSON.parse(raw));
        } catch (e) {}
    }

    const aiAnalyzeBtn = document.getElementById('btn-ai-analyze-gpa');
    if (aiAnalyzeBtn) {
        aiAnalyzeBtn.addEventListener('click', () => {
            if (typeof window.openCopilotWithPrompt === 'function') {
                window.openCopilotWithPrompt('Analyze my current simulated GPA scenario and advise on protecting my scholarship.', true);
            }
        });
    }

    const targetForm = document.getElementById('target-gpa-form');
    const targetInput = document.getElementById('target-gpa-input');

    async function runTargetCalculation(val) {
        const resultBox = document.getElementById('target-gpa-result');
        const summaryEl = document.getElementById('target-summary-text');
        const reqBadge = document.getElementById('target-required-badge');
        const chipsEl = document.getElementById('target-course-chips');
        if (!resultBox || !summaryEl || !reqBadge) return;

        const body = new URLSearchParams();
        body.append('targetGpa', val);

        try {
            const res = await fetch('/gpa/target', {
                method: 'POST',
                headers: Object.assign(
                    { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8', 'Accept': 'application/json' },
                    window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
                ),
                body: body.toString()
            });
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                if (window.showToast) window.showToast(data.error || 'Could not compute target GPA.', 'error');
                return;
            }
            summaryEl.textContent = data.summaryMessage || '';
            if (data.achievableThisSemester) {
                reqBadge.textContent = 'Req. Sem GPA: ' + Number(data.requiredSemesterGpa || 0).toFixed(2)
                    + ' (' + (data.minimumUniformGrade || 'N/A') + ')';
            } else {
                reqBadge.textContent = 'Not reachable in 1 term · ' + (data.minimumUniformGrade || 'Multi-term');
            }
            reqBadge.className = 'target-req-badge tabular-nums '
                + (data.achievableThisSemester ? 'req-ok' : 'req-stretch');

            if (chipsEl && Array.isArray(data.coursePlan)) {
                chipsEl.innerHTML = '';
                data.coursePlan.forEach(cp => {
                    const pill = document.createElement('div');
                    pill.className = 'target-course-pill';
                    pill.innerHTML = `<span class="mono">${window.escapeHtml(cp.code)}</span>
                        <span class="target-course-name">${window.escapeHtml(cp.name)}</span>
                        <strong class="target-grade-badge tabular-nums">${window.escapeHtml(cp.recommendedGrade)}</strong>`;
                    chipsEl.appendChild(pill);
                });
            }
        } catch (err) {
            if (window.showToast) window.showToast('Network error while calculating target GPA.', 'error');
        }
    }

    if (targetForm && targetInput) {
        targetForm.addEventListener('submit', (e) => {
            e.preventDefault();
            runTargetCalculation(targetInput.value);
        });
    }

    document.querySelectorAll('.target-preset-btn').forEach(btn => {
        btn.addEventListener('click', () => {
            const val = btn.getAttribute('data-target');
            if (targetInput && val) {
                targetInput.value = val;
                runTargetCalculation(val);
            }
        });
    });
});

window.getPageCopilotContext = function getPageCopilotContext() {
    const cur = document.getElementById('current-gpa-value')?.textContent || 'N/A';
    const sem = document.getElementById('semester-gpa-value')?.textContent || 'N/A';
    const proj = document.getElementById('projected-gpa-value')?.textContent || 'N/A';
    const standing = document.getElementById('projected-standing-badge')?.textContent || '';
    const grades = Array.from(document.querySelectorAll('.gpa-grade-select')).map(sel => {
        return (sel.getAttribute('data-course-code') || sel.getAttribute('data-course-id')) + '=' + sel.value;
    }).join(', ');
    return `GPA Simulator State: Current GPA=${cur}, Simulated Term GPA=${sem}, Projected Cumulative GPA=${proj} (${standing}). Expected Grades: [${grades || 'none'}].`;
};
