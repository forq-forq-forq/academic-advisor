/* Advisor Portal Interactive Queue Filters */
document.addEventListener('DOMContentLoaded', () => {
    const filterButtons = document.querySelectorAll('[data-review-filter]');
    const cards = document.querySelectorAll('#advisor-submissions-list .submission-card');

    filterButtons.forEach(btn => {
        btn.addEventListener('click', () => {
            const target = btn.getAttribute('data-review-filter');
            cards.forEach(card => {
                const status = card.getAttribute('data-status') || '';
                card.style.display = (target === 'ALL' || status === target) ? 'flex' : 'none';
            });
        });
    });
});
