/* Academic FAQ Interactions: Smooth Accordion, Category-Aware Live Search & Copilot Context */
let lastOpenedFaqContext = '';

function toggleFaqItem(btn) {
    const targetSelector = btn.getAttribute('data-bs-target');
    const collapseEl = targetSelector
        ? document.querySelector(targetSelector)
        : btn.closest('.accordion-item')?.querySelector('.accordion-collapse');
    if (!collapseEl) return;
    const isOpen = collapseEl.classList.contains('show');
    collapseEl.classList.toggle('show', !isOpen);
    btn.classList.toggle('collapsed', isOpen);

    if (!isOpen) {
        const question = btn.textContent.trim();
        const answer = collapseEl.querySelector('.accordion-body span')?.textContent.trim() || '';
        lastOpenedFaqContext = `Student is reading FAQ "${question}": ${answer}`;
    }
}

function askAiFromFaq(btn) {
    const item = btn.closest('.faq-item');
    const question = item ? item.querySelector('.accordion-button')?.textContent.trim() : '';
    const answer = item ? item.querySelector('.accordion-body span')?.textContent.trim() : '';
    lastOpenedFaqContext = question ? `Student clicked "Ask AI" on FAQ "${question}": ${answer}` : '';

    const promptText = question
        ? ('Regarding the SDU regulation "' + question + '": how does this apply to my current GPA and transcript?')
        : 'Can you explain how SDU academic regulations apply to my current standing?';
    if (typeof window.openCopilotWithPrompt === 'function') {
        window.openCopilotWithPrompt(promptText, false);
    }
}

// US-35 Real-time search script (hides empty categories + shows empty state)
function filterFAQ() {
    const input = document.getElementById('faqSearchInput');
    const query = input ? input.value.trim().toLowerCase() : '';
    let totalVisible = 0;

    document.querySelectorAll('.faq-category-group').forEach(group => {
        const items = group.querySelectorAll('.faq-item');
        let groupVisible = 0;
        items.forEach(item => {
            const text = item.innerText.toLowerCase();
            const match = !query || text.includes(query);
            item.style.display = match ? '' : 'none';
            if (match) {
                groupVisible++;
                totalVisible++;
            }
        });
        group.style.display = groupVisible > 0 ? '' : 'none';
    });

    const emptyState = document.getElementById('faq-empty-state');
    if (emptyState) {
        emptyState.style.display = totalVisible === 0 ? 'flex' : 'none';
    }
}

window.getPageCopilotContext = function getPageCopilotContext() {
    return lastOpenedFaqContext;
};

document.addEventListener('DOMContentLoaded', () => {
    const emptyAiBtn = document.getElementById('faq-empty-ai-btn');
    if (emptyAiBtn) {
        emptyAiBtn.addEventListener('click', () => {
            const q = document.getElementById('faqSearchInput')?.value.trim() || '';
            const prompt = q
                ? `I searched the Academic FAQ for "${q}" and didn't find my answer. Can you explain SDU's rule on this?`
                : 'Can you explain SDU academic regulations?';
            if (typeof window.openCopilotWithPrompt === 'function') {
                window.openCopilotWithPrompt(prompt, true);
            }
        });
    }
});
