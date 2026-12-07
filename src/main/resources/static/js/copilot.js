/* Dockable AI Copilot with Safe Markdown Rendering, Course Chips & Contextual Quick Prompts */
(function () {
    'use strict';

    const rootEl = document.getElementById('ai-copilot-root');
    if (!rootEl) return;

    const studentKey = rootEl.getAttribute('data-student-id') || 'guest';
    const storageKey = 'sdu_advisor_copilot_history_' + studentKey;
    const openStateKey = 'sdu_advisor_copilot_open_' + studentKey;
    const dockStateKey = 'sdu_advisor_copilot_docked';

    const fabBtn = document.getElementById('copilot-fab');
    const drawer = document.getElementById('copilot-drawer');
    const dockBtn = document.getElementById('copilot-dock-btn');
    const closeBtn = document.getElementById('copilot-close-btn');
    const clearBtn = document.getElementById('copilot-clear-btn');
    const chatWindow = document.getElementById('chat-window');
    const input = document.getElementById('message-input');
    const sendBtn = document.getElementById('send-btn');
    const validationMsg = document.getElementById('validation-msg');
    const welcomeHint = document.getElementById('welcome-hint');
    const quickPromptsEl = document.getElementById('quick-prompts');

    function isDesktopDockSupported() {
        return window.innerWidth >= 1100;
    }

    function syncBodyDockClass() {
        const isOpen = drawer.classList.contains('open');
        const isDocked = drawer.classList.contains('docked') && isDesktopDockSupported();
        document.body.classList.toggle('copilot-docked', isOpen && isDocked);
        if (dockBtn) {
            dockBtn.textContent = drawer.classList.contains('docked') ? 'Float' : 'Dock';
        }
    }

    function setDockedMode(docked) {
        drawer.classList.toggle('docked', docked);
        try {
            localStorage.setItem(dockStateKey, docked ? '1' : '0');
        } catch (e) {}
        syncBodyDockClass();
    }

    function setDrawerOpen(isOpen) {
        drawer.classList.toggle('open', isOpen);
        if (fabBtn) fabBtn.setAttribute('aria-expanded', String(isOpen));
        try {
            sessionStorage.setItem(openStateKey, isOpen ? '1' : '0');
        } catch (e) {}
        syncBodyDockClass();
        if (isOpen) {
            chatWindow.scrollTop = chatWindow.scrollHeight;
            input.focus();
        }
    }

    window.toggleAdvisorCopilot = function toggleAdvisorCopilot() {
        setDrawerOpen(!drawer.classList.contains('open'));
    };

    if (fabBtn) {
        fabBtn.addEventListener('click', () => setDrawerOpen(!drawer.classList.contains('open')));
    }
    if (dockBtn) {
        dockBtn.addEventListener('click', () => setDockedMode(!drawer.classList.contains('docked')));
    }
    if (closeBtn) {
        closeBtn.addEventListener('click', () => setDrawerOpen(false));
    }
    window.addEventListener('resize', syncBodyDockClass);

    if (clearBtn) {
        clearBtn.addEventListener('click', () => {
            try {
                sessionStorage.removeItem(storageKey);
            } catch (e) {}
            chatWindow.innerHTML = '';
            if (welcomeHint) chatWindow.appendChild(welcomeHint);
        });
    }

    // Per-page context-aware quick prompts (US-42 + US-44)
    function initPageQuickPrompts() {
        if (!quickPromptsEl) return;
        const path = window.location.pathname;
        let prompts = [
            'Build my next semester',
            'What electives fit my career?',
            'Explain this course'
        ];
        if (path.startsWith('/planner')) {
            prompts = [
                'Build my next semester',
                'Is my current cart balanced?',
                'What electives fit my career?'
            ];
        } else if (path.startsWith('/gpa')) {
            prompts = [
                'Analyze my simulated GPA',
                'How can I protect my scholarship?',
                'Build my next semester'
            ];
        } else if (path.startsWith('/profile')) {
            prompts = [
                'Summarize my degree progress',
                'What electives fit my career?',
                'Explain retake policy'
            ];
        } else if (path.startsWith('/faq')) {
            prompts = [
                'How does GPA affect scholarship?',
                'Explain retake policy',
                'Summer school credit limits'
            ];
        }

        quickPromptsEl.innerHTML = '';
        prompts.forEach(text => {
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = 'quick-prompt';
            btn.textContent = text;
            btn.addEventListener('click', () => {
                setDrawerOpen(true);
                input.value = text;
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.focus();
            });
            quickPromptsEl.appendChild(btn);
        });
    }

    // XSS-safe lightweight Markdown + clickable SDU course chips
    function formatInlineMarkdown(escapedText) {
        let html = escapedText;
        html = html.replace(/`([^`]+)`/g, '<code>$1</code>');
        html = html.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
        html = html.replace(/\*([^*\n]+)\*/g, '<em>$1</em>');
        html = html.replace(/\b([A-Z]{2,4}\d{3})\b/g,
            '<button type="button" class="copilot-course-chip" data-course-code="$1">$1</button>');
        return html;
    }

    function renderMarkdownSafe(rawText) {
        const escaped = window.escapeHtml ? window.escapeHtml(rawText) : String(rawText || '');
        const lines = escaped.split(/\r?\n/);
        const out = [];
        let inList = false;

        lines.forEach(line => {
            const trimmed = line.trim();
            const bulletMatch = trimmed.match(/^(?:[-•*]|\d+\.)\s+(.*)$/);
            if (bulletMatch) {
                if (!inList) {
                    out.push('<ul>');
                    inList = true;
                }
                out.push('<li>' + formatInlineMarkdown(bulletMatch[1]) + '</li>');
            } else {
                if (inList) {
                    out.push('</ul>');
                    inList = false;
                }
                if (trimmed.length === 0) {
                    return;
                }
                if (trimmed.startsWith('### ')) {
                    out.push('<p><strong>' + formatInlineMarkdown(trimmed.slice(4)) + '</strong></p>');
                } else {
                    out.push('<p>' + formatInlineMarkdown(trimmed) + '</p>');
                }
            }
        });
        if (inList) out.push('</ul>');
        return out.join('');
    }

    // Delegate clicks on course chips inside AI chat
    chatWindow.addEventListener('click', (e) => {
        const chip = e.target.closest('.copilot-course-chip');
        if (!chip) return;
        const code = chip.getAttribute('data-course-code');
        if (!code) return;
        const catalogMatch = document.querySelector(`.catalog-item[data-course-code="${code}"]`);
        if (catalogMatch && typeof window.openCourseDetailModal === 'function') {
            window.openCourseDetailModal(catalogMatch.getAttribute('data-course-id'));
        } else {
            window.location.href = '/planner?courseCode=' + encodeURIComponent(code);
        }
    });

    function loadSavedMessages() {
        try {
            const raw = sessionStorage.getItem(storageKey);
            if (!raw) return;
            const items = JSON.parse(raw);
            if (Array.isArray(items) && items.length > 0) {
                if (welcomeHint && welcomeHint.parentNode) welcomeHint.remove();
                items.forEach(item => appendBubbleDOM(item.role, item.text, item.recommendations));
            }
        } catch (e) {}
    }

    function saveMessageToHistory(role, text, recommendations) {
        try {
            const raw = sessionStorage.getItem(storageKey);
            const items = raw ? JSON.parse(raw) : [];
            items.push({ role, text, recommendations: recommendations || [] });
            sessionStorage.setItem(storageKey, JSON.stringify(items.slice(-30)));
        } catch (e) {}
    }

    initPageQuickPrompts();
    loadSavedMessages();
    try {
        if (localStorage.getItem(dockStateKey) === '1') {
            drawer.classList.add('docked');
        }
        if (sessionStorage.getItem(openStateKey) === '1') {
            setDrawerOpen(true);
        } else {
            syncBodyDockClass();
        }
    } catch (e) {}

    input.addEventListener('input', () => {
        input.style.height = 'auto';
        input.style.height = Math.min(input.scrollHeight, 92) + 'px';
        if (input.value.trim()) {
            input.classList.remove('invalid');
            validationMsg.textContent = '';
        }
    });

    input.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            sendMessage();
        }
    });

    sendBtn.addEventListener('click', sendMessage);

    window.openCopilotWithPrompt = function (promptText, autoSend) {
        setDrawerOpen(true);
        input.value = promptText || '';
        input.dispatchEvent(new Event('input', { bubbles: true }));
        if (autoSend && input.value.trim()) {
            sendMessage();
        } else {
            input.focus();
        }
    };

    function sendMessage() {
        const text = input.value.trim();
        if (!text) {
            input.classList.add('invalid');
            validationMsg.textContent = 'Please enter a message before sending.';
            input.focus();
            return;
        }

        input.classList.remove('invalid');
        validationMsg.textContent = '';
        if (welcomeHint && welcomeHint.parentNode) welcomeHint.remove();

        appendBubble('user', text);
        input.value = '';
        input.style.height = 'auto';
        sendBtn.disabled = true;

        const typingRow = appendSkeletonIndicator();
        const formData = new FormData();
        formData.append('message', text);
        formData.append('page', window.location.pathname);

        if (typeof window.getPageCopilotContext === 'function') {
            try {
                const ctx = window.getPageCopilotContext();
                if (ctx) formData.append('context', ctx);
            } catch (e) {}
        }

        fetch('/dashboard/chat', {
            method: 'POST',
            headers: window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {},
            body: formData
        })
            .then(async res => {
                if (res.status === 401) {
                    window.location.href = '/login';
                    return null;
                }
                return res.json();
            })
            .then(data => {
                typingRow.remove();
                if (!data) return;
                if (data.reply) {
                    appendBubble('ai', data.reply, data.recommendations);
                } else {
                    appendBubble('ai', data.error || 'Unexpected error. Please try again.');
                }
            })
            .catch(() => {
                typingRow.remove();
                appendBubble('ai', 'Could not reach the advisor right now. Check your connection and try again.');
            })
            .finally(() => {
                sendBtn.disabled = false;
                input.focus();
            });
    }

    function appendBubble(role, text, recommendations) {
        saveMessageToHistory(role, text, recommendations);
        return appendBubbleDOM(role, text, recommendations);
    }

    function appendBubbleDOM(role, text, recommendations) {
        const row = document.createElement('div');
        row.className = 'msg-row ' + role;

        const av = document.createElement('div');
        av.className = 'avatar ' + (role === 'user' ? 'user-av' : 'ai-av');
        av.textContent = role === 'user' ? 'Me' : 'AI';

        const bubble = document.createElement('div');
        bubble.className = 'bubble';

        if (role === 'ai') {
            const md = document.createElement('div');
            md.className = 'md-body';
            md.innerHTML = renderMarkdownSafe(text);
            bubble.appendChild(md);
        } else {
            bubble.textContent = text;
        }

        if (role === 'ai' && Array.isArray(recommendations) && recommendations.length > 0) {
            const recList = document.createElement('div');
            recList.className = 'copilot-rec-list';
            recommendations.forEach(rec => {
                const card = document.createElement('div');
                card.className = 'copilot-rec-card';

                const header = document.createElement('div');
                header.className = 'copilot-rec-header';

                const title = document.createElement('span');
                title.className = 'copilot-rec-title';
                title.textContent = rec.code + ' — ' + rec.name;

                const meta = document.createElement('span');
                meta.className = 'copilot-rec-meta';
                meta.textContent = rec.credits + ' ECTS · ' + (rec.courseType || 'COURSE');

                header.appendChild(title);
                header.appendChild(meta);

                const reason = document.createElement('div');
                reason.className = 'copilot-rec-reason';
                reason.textContent = 'Why this course: ' + (rec.reason || 'Recommended for your degree plan.');

                const addBtn = document.createElement('button');
                addBtn.type = 'button';
                addBtn.className = 'copilot-rec-add-btn';
                if (rec.inCart) {
                    addBtn.disabled = true;
                    addBtn.textContent = 'In Cart ✓';
                } else {
                    addBtn.textContent = '+ Add to Cart';
                    addBtn.addEventListener('click', () => addRecommendedCourseToCart(rec.courseId, addBtn));
                }

                card.appendChild(header);
                card.appendChild(reason);
                card.appendChild(addBtn);
                recList.appendChild(card);
            });
            bubble.appendChild(recList);
        }

        if (role === 'user') {
            row.appendChild(bubble);
            row.appendChild(av);
        } else {
            row.appendChild(av);
            row.appendChild(bubble);
        }

        chatWindow.appendChild(row);
        chatWindow.scrollTop = chatWindow.scrollHeight;
        return row;
    }

    function addRecommendedCourseToCart(courseId, btnEl) {
        if (typeof window.addCourse === 'function') {
            window.addCourse(String(courseId));
            btnEl.disabled = true;
            btnEl.textContent = 'Added ✓';
            return;
        }
        btnEl.disabled = true;
        btnEl.textContent = 'Adding…';
        fetch('/planner/cart/add?courseId=' + encodeURIComponent(courseId), {
            method: 'POST',
            headers: window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
        })
            .then(res => res.json().then(body => ({ ok: res.ok, body })))
            .then(({ ok, body }) => {
                if (ok) {
                    btnEl.textContent = 'Added to Cart ✓';
                    if (window.showToast) window.showToast('Course added to your semester cart.', 'success');
                } else {
                    btnEl.disabled = false;
                    btnEl.textContent = '+ Add to Cart';
                    if (window.showToast) {
                        window.showToast(body.error || 'Could not add course to cart.', 'error');
                    }
                }
            })
            .catch(() => {
                btnEl.disabled = false;
                btnEl.textContent = '+ Add to Cart';
                if (window.showToast) window.showToast('Network error while adding course.', 'error');
            });
    }

    function appendSkeletonIndicator() {
        const row = document.createElement('div');
        row.className = 'msg-row ai';

        const av = document.createElement('div');
        av.className = 'avatar ai-av';
        av.textContent = 'AI';

        const skel = document.createElement('div');
        skel.className = 'copilot-skeleton-bubble';
        skel.innerHTML = '<div class="copilot-skeleton-label">Analyzing transcript &amp; prerequisites…</div>'
            + '<div class="skeleton-line" style="width: 92%;"></div>'
            + '<div class="skeleton-line" style="width: 74%;"></div>';

        row.appendChild(av);
        row.appendChild(skel);
        chatWindow.appendChild(row);
        chatWindow.scrollTop = chatWindow.scrollHeight;
        return row;
    }

    // ── Apple Intelligence Multi-Mode Switcher (Chat / Syllabus PDF / Job Match) ──
    const modeButtons = document.querySelectorAll('[data-copilot-mode]');
    const panelChat = document.getElementById('copilot-panel-chat');
    const panelSyllabus = document.getElementById('copilot-panel-syllabus');
    const panelJob = document.getElementById('copilot-panel-job');

    function setCopilotMode(mode) {
        if (panelChat) panelChat.style.display = mode === 'chat' ? 'flex' : 'none';
        if (panelSyllabus) panelSyllabus.style.display = mode === 'syllabus' ? 'flex' : 'none';
        if (panelJob) panelJob.style.display = mode === 'job' ? 'flex' : 'none';
    }

    modeButtons.forEach(btn => {
        btn.addEventListener('click', () => setCopilotMode(btn.getAttribute('data-copilot-mode')));
    });

    const syllabusForm = document.getElementById('copilot-syllabus-form');
    const syllabusFileInput = document.getElementById('syllabus-file-input');
    const syllabusFileLabel = document.getElementById('syllabus-file-label');
    const syllabusResultArea = document.getElementById('syllabus-result-area');

    if (syllabusFileInput && syllabusFileLabel) {
        syllabusFileInput.addEventListener('change', () => {
            const f = syllabusFileInput.files && syllabusFileInput.files[0];
            syllabusFileLabel.textContent = f ? f.name : 'Choose Syllabus PDF or TXT';
        });
    }

    if (syllabusForm && syllabusFileInput && syllabusResultArea) {
        syllabusForm.addEventListener('submit', async (e) => {
            e.preventDefault();
            if (!syllabusFileInput.files || !syllabusFileInput.files[0]) return;
            const btn = document.getElementById('btn-analyze-syllabus');
            if (btn) btn.disabled = true;
            syllabusResultArea.innerHTML = '<div class="syllabus-result-card"><div class="skeleton-line" style="width:90%"></div><div class="skeleton-line" style="width:65%"></div></div>';

            const fd = new FormData();
            fd.append('file', syllabusFileInput.files[0]);
            const hint = document.getElementById('syllabus-course-hint');
            if (hint && hint.value.trim()) fd.append('courseHint', hint.value.trim());

            try {
                const res = await fetch('/api/copilot/analyze-syllabus', {
                    method: 'POST',
                    headers: window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {},
                    body: fd
                });
                const data = await res.json();
                if (!res.ok) {
                    syllabusResultArea.innerHTML = `<div class="syllabus-result-card">${window.escapeHtml(data.error || 'Analysis failed.')}</div>`;
                } else {
                    const stackHtml = (data.techStack || []).map(s => `<span class="skill-chip">${window.escapeHtml(s)}</span>`).join('');
                    syllabusResultArea.innerHTML = `
                        <div class="syllabus-result-card">
                            <div style="display:flex;justify-content:space-between;align-items:center;gap:0.4rem;">
                                <strong>${window.escapeHtml(data.courseTitle)}</strong>
                                <span class="copilot-engine-tag">${window.escapeHtml(data.engineUsed)}</span>
                            </div>
                            <div class="tool-metrics-row">
                                <div class="tool-metric-pill"><strong>~${data.estimatedWeeklyHours}h</strong><span>Weekly Load</span></div>
                                <div class="tool-metric-pill"><strong>${data.estimatedDifficulty}/5</strong><span>Difficulty</span></div>
                                <div class="tool-metric-pill"><strong>${data.careerRelevanceScore}%</strong><span>Career Fit</span></div>
                            </div>
                            <div class="skill-chips-wrap">${stackHtml}</div>
                            <div><strong>Workload:</strong> ${window.escapeHtml(data.workloadSummary)}</div>
                            <div><strong>Career Fit:</strong> ${window.escapeHtml(data.careerFitSummary)}</div>
                        </div>`;
                }
            } catch (err) {
                syllabusResultArea.innerHTML = '<div class="syllabus-result-card">Network error while analyzing syllabus.</div>';
            } finally {
                if (btn) btn.disabled = false;
            }
        });
    }

    const jobForm = document.getElementById('copilot-job-form');
    const jobInput = document.getElementById('job-description-input');
    const jobResultArea = document.getElementById('job-result-area');

    if (jobForm && jobInput && jobResultArea) {
        jobForm.addEventListener('submit', async (e) => {
            e.preventDefault();
            const text = jobInput.value.trim();
            if (!text) return;
            const btn = document.getElementById('btn-match-job');
            if (btn) btn.disabled = true;
            jobResultArea.innerHTML = '<div class="job-match-card"><div class="skeleton-line" style="width:88%"></div><div class="skeleton-line" style="width:72%"></div></div>';

            const fd = new URLSearchParams();
            fd.append('jobDescription', text);

            try {
                const res = await fetch('/api/copilot/match-job', {
                    method: 'POST',
                    headers: Object.assign({ 'Content-Type': 'application/x-www-form-urlencoded' },
                        window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}),
                    body: fd.toString()
                });
                const data = await res.json();
                if (!res.ok) {
                    jobResultArea.innerHTML = `<div class="job-match-card">${window.escapeHtml(data.error || 'Could not match job skills.')}</div>`;
                } else {
                    const chips = (data.extractedSkills || []).map(s => `<span class="skill-chip">${window.escapeHtml(s)}</span>`).join('');
                    let html = `<div class="job-match-card">
                        <div class="copilot-engine-tag">${window.escapeHtml(data.engineUsed)}</div>
                        <div>${window.escapeHtml(data.summary)}</div>
                        <div class="skill-chips-wrap">${chips}</div>
                    </div>`;
                    (data.matchedCourses || []).forEach(c => {
                        const disabled = c.inCart || c.completed || !c.prerequisitesMet;
                        const label = c.completed ? 'Completed' : (c.inCart ? 'In Cart ✓' : (c.prerequisitesMet ? '+ Add to Cart' : 'Prereqs Pending'));
                        html += `<div class="copilot-rec-card">
                            <div class="copilot-rec-header">
                                <span class="copilot-rec-title">${window.escapeHtml(c.code)} — ${window.escapeHtml(c.name)}</span>
                                <span class="copilot-rec-meta">${c.relevanceScore}% fit · ${c.credits} ECTS</span>
                            </div>
                            <div class="copilot-rec-reason">${window.escapeHtml(c.reason)}</div>
                            <button type="button" class="copilot-rec-add-btn job-add-btn" data-course-id="${c.courseId}" ${disabled ? 'disabled' : ''}>${label}</button>
                        </div>`;
                    });
                    jobResultArea.innerHTML = html;
                    jobResultArea.querySelectorAll('.job-add-btn:not([disabled])').forEach(addBtn => {
                        addBtn.addEventListener('click', () => addRecommendedCourseToCart(addBtn.getAttribute('data-course-id'), addBtn));
                    });
                }
            } catch (err) {
                jobResultArea.innerHTML = '<div class="job-match-card">Network error while matching job requirements.</div>';
            } finally {
                if (btn) btn.disabled = false;
            }
        });
    }
})();
