/* Transcript & Profile Page Interactions */
function prefillTranscriptForm(btn) {
    const courseId = btn.getAttribute('data-course-id');
    const grade = btn.getAttribute('data-grade');
    const semester = btn.getAttribute('data-semester');

    const courseSelect = document.getElementById('courseId');
    const gradeSelect = document.getElementById('letterGrade');
    const semesterInput = document.getElementById('semesterTaken');

    if (courseId && courseSelect) courseSelect.value = courseId;
    if (grade && grade !== 'Not recorded' && gradeSelect) gradeSelect.value = grade;
    if (semester && semester !== 'Not recorded' && semesterInput) semesterInput.value = semester;
    if (courseSelect) courseSelect.focus();
}

document.addEventListener('DOMContentLoaded', () => {
    const filterInput = document.getElementById('transcript-search-input');
    if (filterInput) {
        filterInput.addEventListener('input', () => {
            const q = filterInput.value.trim().toLowerCase();
            document.querySelectorAll('.transcript-row').forEach(row => {
                row.style.display = (!q || row.innerText.toLowerCase().includes(q)) ? '' : 'none';
            });
        });
    }

    const goalInput = document.getElementById('careerGoal');
    const chips = document.querySelectorAll('#profile-career-presets .preset-chip');
    function syncChips() {
        if (!goalInput) return;
        const cur = goalInput.value.trim().toLowerCase();
        chips.forEach(chip => {
            const target = (chip.getAttribute('data-goal') || '').trim().toLowerCase();
            chip.classList.toggle('active', Boolean(cur) && cur === target);
        });
    }
    if (goalInput && chips.length > 0) {
        chips.forEach(chip => {
            chip.addEventListener('click', () => {
                goalInput.value = chip.getAttribute('data-goal') || '';
                syncChips();
                goalInput.focus();
            });
        });
        goalInput.addEventListener('input', syncChips);
        syncChips();
    }
});
