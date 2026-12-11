document.addEventListener('DOMContentLoaded', () => {
    const facultySelect = document.getElementById('facultyCode');
    const majorSelect = document.getElementById('majorCode');
    const studentIdInput = document.getElementById('studentId');
    const studentIdHint = document.getElementById('studentId-format-hint');
    const emailPreviewText = document.getElementById('email-preview-text');
    const transcriptFileInput = document.getElementById('transcriptFile');
    const transcriptFileLabel = document.getElementById('transcript-file-label');

    function filterMajors() {
        if (!facultySelect || !majorSelect) return;
        const selectedFaculty = facultySelect.value;
        let visibleCount = 0;
        let lastVisibleValue = '';

        for (const option of majorSelect.options) {
            if (!option.value) {
                option.hidden = false;
                continue;
            }
            const belongs = !selectedFaculty || (option.getAttribute('data-faculty-code') === selectedFaculty);
            option.hidden = !belongs;
            if (belongs) {
                visibleCount++;
                lastVisibleValue = option.value;
            }
        }

        if (majorSelect.selectedOptions[0]?.hidden) {
            majorSelect.value = '';
        }
        if (visibleCount === 1 && !majorSelect.value) {
            majorSelect.value = lastVisibleValue;
        }
    }

    if (facultySelect && facultySelect.options.length === 2 && !facultySelect.value) {
        facultySelect.selectedIndex = 1;
    }

    if (studentIdInput) {
        const syncStudentIdPreview = () => {
            const digitsOnly = (studentIdInput.value || '').replace(/\D/g, '').slice(0, 9);
            if (studentIdInput.value !== digitsOnly) {
                studentIdInput.value = digitsOnly;
            }
            if (emailPreviewText) {
                emailPreviewText.textContent = digitsOnly ? (digitsOnly + '@sdu.edu.kz') : 'your-id@sdu.edu.kz';
            }
            if (studentIdHint) {
                const invalid = digitsOnly.length > 0 && digitsOnly.length !== 9;
                studentIdInput.classList.toggle('input-error', invalid);
                studentIdHint.classList.toggle('visible', invalid);
            }
        };
        studentIdInput.addEventListener('input', syncStudentIdPreview);
        syncStudentIdPreview();
    }

    if (transcriptFileInput && transcriptFileLabel) {
        transcriptFileInput.addEventListener('change', () => {
            const f = transcriptFileInput.files && transcriptFileInput.files[0];
            transcriptFileLabel.textContent = f
                ? ('Selected: ' + f.name)
                : 'Upload SDU Transcript PDF to auto-import GPA & completed courses';
        });
    }

    if (facultySelect) {
        facultySelect.addEventListener('change', filterMajors);
        filterMajors();
    }

    const careerGoalInput = document.getElementById('careerGoal');
    const aspirationChips = document.querySelectorAll('#aspiration-presets .aspiration-chip');

    function syncAspirationChips() {
        if (!careerGoalInput) return;
        const current = careerGoalInput.value.trim().toLowerCase();
        aspirationChips.forEach(chip => {
            const target = (chip.dataset.goal || '').trim().toLowerCase();
            chip.classList.toggle('active', Boolean(current) && current === target);
        });
    }

    if (careerGoalInput && aspirationChips.length > 0) {
        aspirationChips.forEach(chip => {
            chip.addEventListener('click', () => {
                careerGoalInput.value = chip.dataset.goal || '';
                syncAspirationChips();
                careerGoalInput.focus();
            });
        });
        careerGoalInput.addEventListener('input', syncAspirationChips);
        syncAspirationChips();
    }

    const passwordInput = document.getElementById('password');
    const confirmInput = document.getElementById('confirmPassword');
    const meterWrap = document.getElementById('pw-meter-wrap');
    const meterLabel = document.getElementById('pw-strength-label');
    const confirmHint = document.getElementById('pw-match-hint');

    function evaluatePassword() {
        if (!passwordInput || !meterWrap) return;
        const pw = passwordInput.value || '';
        const checks = {
            len: pw.length >= 12,
            upper: /[A-Z]/.test(pw),
            lower: /[a-z]/.test(pw),
            numsym: /[0-9]/.test(pw) && /[^A-Za-z0-9]/.test(pw)
        };

        let score = 0;
        Object.entries(checks).forEach(([key, ok]) => {
            if (ok) score++;
            const ruleEl = meterWrap.querySelector(`[data-rule="${key}"]`);
            if (ruleEl) ruleEl.classList.toggle('met', ok);
        });

        meterWrap.setAttribute('data-strength', pw ? String(Math.max(1, score)) : '0');
        if (meterLabel) {
            const labels = ['Enter a password', 'Weak', 'Fair', 'Good', 'Strong'];
            meterLabel.textContent = pw ? labels[score] || 'Weak' : labels[0];
        }
        checkPasswordMatch();
    }

    function checkPasswordMatch() {
        if (!passwordInput || !confirmInput || !confirmHint) return;
        const pw = passwordInput.value || '';
        const cf = confirmInput.value || '';
        if (!cf) {
            confirmHint.classList.remove('visible');
            confirmInput.classList.remove('input-error');
            return;
        }
        const mismatch = pw !== cf;
        confirmInput.classList.toggle('input-error', mismatch);
        confirmHint.classList.toggle('visible', mismatch);
    }

    if (passwordInput) {
        passwordInput.addEventListener('input', evaluatePassword);
        evaluatePassword();
    }
    if (confirmInput) {
        confirmInput.addEventListener('input', checkPasswordMatch);
    }
});
