/* Dockable, Resizable & Fullscreen AI Copilot with Rich Markdown, Local Math, Follow-Up Chips & Action Cards */
(function () {
    'use strict';

    const rootEl = document.getElementById('ai-copilot-root');
    if (!rootEl) return;

    const studentKey = rootEl.getAttribute('data-student-id') || 'guest';
    const storageKey = 'sdu_advisor_copilot_history_' + studentKey;
    const openStateKey = 'sdu_advisor_copilot_open_' + studentKey;
    const dockStateKey = 'sdu_advisor_copilot_docked';
    const widthStateKey = 'sdu_advisor_copilot_width';
    const fullscreenStateKey = 'sdu_advisor_copilot_fullscreen';

    const fabBtn = document.getElementById('copilot-fab');
    const backdrop = document.getElementById('copilot-backdrop');
    const drawer = document.getElementById('copilot-drawer');
    const resizeHandle = document.getElementById('copilot-resize-handle');
    const dockBtn = document.getElementById('copilot-dock-btn');
    const clearBtn = document.getElementById('copilot-clear-btn');
    const fullscreenBtn = document.getElementById('copilot-fullscreen-btn');
    const fsExpandIcon = document.getElementById('copilot-fs-expand-icon');
    const fsCompressIcon = document.getElementById('copilot-fs-compress-icon');
    const closeBtn = document.getElementById('copilot-close-btn');
    const chatWindow = document.getElementById('chat-window');
    const input = document.getElementById('message-input');
    const sendBtn = document.getElementById('send-btn');
    const validationMsg = document.getElementById('validation-msg');
    const welcomeHint = document.getElementById('welcome-hint');
    const quickPromptsEl = document.getElementById('quick-prompts');

    let activeAbortController = null;
    let userAbortedStream = false;

    function isDesktopDockSupported() {
        return window.innerWidth >= 1100;
    }

    function clampDockWidth(rawWidth) {
        const minW = 340;
        const maxW = Math.max(minW, Math.min(720, Math.floor(window.innerWidth * 0.55)));
        return Math.max(minW, Math.min(maxW, Math.round(rawWidth)));
    }

    function applyDockWidth(rawWidth, persist) {
        const clamped = clampDockWidth(rawWidth);
        document.documentElement.style.setProperty('--copilot-dock-width', clamped + 'px');
        if (persist) {
            try {
                localStorage.setItem(widthStateKey, String(clamped));
            } catch (e) {}
        }
        return clamped;
    }

    function syncBodyDockClass() {
        const isOpen = drawer.classList.contains('open');
        const isFullscreen = drawer.classList.contains('fullscreen');
        const isDocked = drawer.classList.contains('docked') && isDesktopDockSupported() && !isFullscreen;
        document.body.classList.toggle('copilot-docked', isOpen && isDocked);
        document.body.classList.toggle('copilot-fullscreen', isOpen && isFullscreen);
        if (backdrop) {
            backdrop.classList.toggle('open', isOpen && isFullscreen);
        }
        if (dockBtn) {
            dockBtn.textContent = drawer.classList.contains('docked') ? 'Float' : 'Dock';
        }
        if (fullscreenBtn) {
            fullscreenBtn.setAttribute('aria-pressed', String(isFullscreen));
            fullscreenBtn.title = isFullscreen ? 'Exit fullscreen (Esc)' : 'Fullscreen mode';
        }
        if (fsExpandIcon && fsCompressIcon) {
            fsExpandIcon.style.display = isFullscreen ? 'none' : 'block';
            fsCompressIcon.style.display = isFullscreen ? 'block' : 'none';
        }
    }

    function setDockedMode(docked) {
        drawer.classList.toggle('docked', docked);
        try {
            localStorage.setItem(dockStateKey, docked ? '1' : '0');
        } catch (e) {}
        syncBodyDockClass();
    }

    function setFullscreenMode(isFull) {
        drawer.classList.toggle('fullscreen', isFull);
        if (isFull && !drawer.classList.contains('open')) {
            drawer.classList.add('open');
        }
        try {
            sessionStorage.setItem(fullscreenStateKey, isFull ? '1' : '0');
        } catch (e) {}
        syncBodyDockClass();
        if (isFull) {
            chatWindow.scrollTop = chatWindow.scrollHeight;
            input.focus();
        }
    }

    function setDrawerOpen(isOpen) {
        drawer.classList.toggle('open', isOpen);
        if (!isOpen && drawer.classList.contains('fullscreen')) {
            drawer.classList.remove('fullscreen');
            try {
                sessionStorage.setItem(fullscreenStateKey, '0');
            } catch (e) {}
        }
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
        dockBtn.addEventListener('click', () => {
            if (drawer.classList.contains('fullscreen')) {
                setFullscreenMode(false);
            }
            setDockedMode(!drawer.classList.contains('docked'));
        });
    }
    if (fullscreenBtn) {
        fullscreenBtn.addEventListener('click', () => setFullscreenMode(!drawer.classList.contains('fullscreen')));
    }
    if (backdrop) {
        backdrop.addEventListener('click', () => setFullscreenMode(false));
    }
    if (closeBtn) {
        closeBtn.addEventListener('click', () => setDrawerOpen(false));
    }
    window.addEventListener('resize', () => {
        try {
            const savedW = parseInt(localStorage.getItem(widthStateKey) || '', 10);
            if (!Number.isNaN(savedW)) applyDockWidth(savedW, false);
        } catch (e) {}
        syncBodyDockClass();
    });

    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && drawer.classList.contains('open')) {
            if (drawer.classList.contains('fullscreen')) {
                e.preventDefault();
                setFullscreenMode(false);
            } else if (!drawer.classList.contains('docked')) {
                e.preventDefault();
                setDrawerOpen(false);
            }
        }
    });

    // Left-edge drag resize for Dock mode
    if (resizeHandle) {
        let dragging = false;
        const onPointerMove = (e) => {
            if (!dragging) return;
            const clientX = e.clientX !== undefined ? e.clientX : (e.touches && e.touches[0] ? e.touches[0].clientX : null);
            if (clientX == null) return;
            applyDockWidth(window.innerWidth - clientX, false);
        };
        const stopDragging = () => {
            if (!dragging) return;
            dragging = false;
            document.body.classList.remove('copilot-resizing');
            const currentVar = getComputedStyle(document.documentElement).getPropertyValue('--copilot-dock-width');
            const parsed = parseInt(currentVar, 10);
            if (!Number.isNaN(parsed)) {
                applyDockWidth(parsed, true);
            }
            document.removeEventListener('mousemove', onPointerMove);
            document.removeEventListener('mouseup', stopDragging);
        };
        resizeHandle.addEventListener('mousedown', (e) => {
            if (!drawer.classList.contains('docked') || drawer.classList.contains('fullscreen') || !isDesktopDockSupported()) {
                return;
            }
            e.preventDefault();
            dragging = true;
            document.body.classList.add('copilot-resizing');
            document.addEventListener('mousemove', onPointerMove);
            document.addEventListener('mouseup', stopDragging);
        });
        resizeHandle.addEventListener('dblclick', () => {
            applyDockWidth(380, true);
        });
    }

    if (clearBtn) {
        clearBtn.addEventListener('click', () => {
            if (activeAbortController) {
                userAbortedStream = true;
                activeAbortController.abort();
            }
            try {
                localStorage.removeItem(storageKey);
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
            'Design a custom roadmap',
            'Analyze my scholarship safety'
        ];
        if (path.startsWith('/planner')) {
            prompts = [
                'Build my next semester',
                'Design a custom roadmap',
                'Is my current cart balanced?'
            ];
        } else if (path.startsWith('/gpa')) {
            prompts = [
                'Analyze my simulated GPA',
                'How can I protect my scholarship?',
                'Which courses should I retake?'
            ];
        } else if (path.startsWith('/profile')) {
            prompts = [
                'Summarize my degree progress',
                'Which courses should I retake?',
                'Design a custom roadmap'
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

    // ── Local XSS-Safe Math & Full Markdown Renderer ──
    function esc(str) {
        if (window.escapeHtml) return window.escapeHtml(str);
        return String(str == null ? '' : str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function replaceBalancedCommand(inputStr, cmdName, transformFn) {
        let result = inputStr;
        const needle = '\\' + cmdName + '{';
        let guard = 0;
        while (guard++ < 30) {
            const idx = result.indexOf(needle);
            if (idx === -1) break;
            const args = [];
            let pos = idx + needle.length - 1;
            let failed = false;
            const expectedArgs = cmdName === 'frac' ? 2 : 1;
            for (let a = 0; a < expectedArgs; a++) {
                if (result[pos] !== '{') {
                    failed = true;
                    break;
                }
                let depth = 0;
                const start = pos + 1;
                let end = -1;
                for (let i = pos; i < result.length; i++) {
                    if (result[i] === '{') depth++;
                    else if (result[i] === '}') {
                        depth--;
                        if (depth === 0) {
                            end = i;
                            break;
                        }
                    }
                }
                if (end === -1) {
                    failed = true;
                    break;
                }
                args.push(result.slice(start, end));
                pos = end + 1;
            }
            if (failed) break;
            const replacement = transformFn(args);
            result = result.slice(0, idx) + replacement + result.slice(pos);
        }
        return result;
    }

    function formatMathExpression(rawExpr) {
        let s = esc(String(rawExpr || '').trim());
        s = replaceBalancedCommand(s, 'text', args => '<span>' + args[0] + '</span>');
        s = replaceBalancedCommand(s, 'mathrm', args => '<span>' + args[0] + '</span>');
        s = replaceBalancedCommand(s, 'frac', args =>
            '<span class="math-frac"><span class="math-num">' + formatMathSymbolsOnly(args[0]) + '</span>'
            + '<span class="math-den">' + formatMathSymbolsOnly(args[1]) + '</span></span>');
        return formatMathSymbolsOnly(s);
    }

    function formatMathSymbolsOnly(s) {
        const replacements = [
            [/\\geq?|\\ge\b/g, '≥'],
            [/\\leq?|\\le\b/g, '≤'],
            [/\\neq|\\ne\b/g, '≠'],
            [/\\approx/g, '≈'],
            [/\\times/g, '×'],
            [/\\cdot/g, '·'],
            [/\\div/g, '÷'],
            [/\\pm/g, '±'],
            [/\\sum/g, '∑'],
            [/\\prod/g, '∏'],
            [/\\sqrt/g, '√'],
            [/\\infty/g, '∞'],
            [/\\rightarrow|\\to\b/g, '→'],
            [/\\leftarrow/g, '←'],
            [/\\alpha/g, 'α'],
            [/\\beta/g, 'β'],
            [/\\gamma/g, 'γ'],
            [/\\delta/g, 'Δ'],
            [/\\sigma/g, 'σ'],
            [/\\left|\\right/g, '']
        ];
        replacements.forEach(([re, val]) => {
            s = s.replace(re, val);
        });
        s = s.replace(/\^\{([^}]+)\}/g, '<sup>$1</sup>');
        s = s.replace(/\^([A-Za-z0-9+-])/g, '<sup>$1</sup>');
        s = s.replace(/_\{([^}]+)\}/g, '<sub>$1</sub>');
        s = s.replace(/_([A-Za-z0-9]+)/g, '<sub>$1</sub>');
        s = s.replace(/\\([a-zA-Z]+)/g, '$1');
        return s;
    }

    function formatInlineRich(rawSegment) {
        const tokens = [];
        const addToken = (html) => {
            const key = '@@INL_' + tokens.length + '@@';
            tokens.push({ key, html });
            return key;
        };

        let working = String(rawSegment || '');

        // Protect inline code before escaping/formatting
        working = working.replace(/`([^`\n]+)`/g, (_, code) =>
            addToken('<code>' + esc(code) + '</code>'));

        // Protect inline math \( ... \) or $ ... $ (skip currency like $100)
        working = working.replace(/\\\((.+?)\\\)/g, (_, expr) =>
            addToken('<span class="math-inline">' + formatMathExpression(expr) + '</span>'));

        working = working.replace(/\$(?!\s)([^$\n]+?)(?<!\s)\$/g, (full, expr) => {
            const trimmedExpr = expr.trim();
            if (/^\d+(?:[.,]\d+)?$/.test(trimmedExpr)) {
                return full;
            }
            return addToken('<span class="math-inline">' + formatMathExpression(trimmedExpr) + '</span>');
        });

        let escaped = esc(working);
        escaped = escaped.replace(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>');
        escaped = escaped.replace(/\*([^*\n]+)\*/g, '<em>$1</em>');
        escaped = escaped.replace(/\b([A-Z]{2,4}\d{3})\b/g,
            '<button type="button" class="copilot-course-chip" data-course-code="$1">$1</button>');

        tokens.forEach(tok => {
            escaped = escaped.split(tok.key).join(tok.html);
        });
        return escaped;
    }

    function isTableSeparatorLine(line) {
        const trimmed = line.trim();
        return /^\|?(\s*:?-{3,}:?\s*\|)+\s*$/.test(trimmed) || /^\|(\s*:?-{3,}:?\s*\|?)+$/.test(trimmed);
    }

    function splitTableCells(line) {
        let trimmed = line.trim();
        if (trimmed.startsWith('|')) trimmed = trimmed.slice(1);
        if (trimmed.endsWith('|')) trimmed = trimmed.slice(0, -1);
        return trimmed.split('|').map(cell => cell.trim());
    }

    function renderMarkdownSafe(rawText) {
        const blockTokens = [];
        const addBlockToken = (html) => {
            const key = '\n@@BLK_' + blockTokens.length + '@@\n';
            blockTokens.push({ key: key.trim(), html });
            return key;
        };

        let text = String(rawText || '');

        // Extract fenced code blocks first
        text = text.replace(/```([a-zA-Z0-9_-]*)\r?\n([\s\S]*?)```/g, (_, lang, code) =>
            addBlockToken('<pre><code>' + esc(code.replace(/\r?\n$/, '')) + '</code></pre>'));

        // Extract display math $$...$$ and \[...\]
        text = text.replace(/\$\$([\s\S]*?)\$\$/g, (_, expr) =>
            addBlockToken('<div class="math-block">' + formatMathExpression(expr) + '</div>'));
        text = text.replace(/\\\[([\s\S]*?)\\\]/g, (_, expr) =>
            addBlockToken('<div class="math-block">' + formatMathExpression(expr) + '</div>'));

        const lines = text.split(/\r?\n/);
        const out = [];
        let i = 0;

        while (i < lines.length) {
            const rawLine = lines[i];
            const trimmed = rawLine.trim();

            if (!trimmed) {
                i++;
                continue;
            }

            if (/^@@BLK_\d+@@$/.test(trimmed)) {
                out.push(trimmed);
                i++;
                continue;
            }

            // Horizontal rule
            if (/^(-{3,}|\*{3,})$/.test(trimmed)) {
                out.push('<hr>');
                i++;
                continue;
            }

            // Markdown table detection (header + separator + body rows)
            if (trimmed.includes('|') && i + 1 < lines.length && isTableSeparatorLine(lines[i + 1])) {
                const headers = splitTableCells(rawLine);
                i += 2;
                const rows = [];
                while (i < lines.length) {
                    const rowLine = lines[i].trim();
                    if (!rowLine || !rowLine.includes('|') || isTableSeparatorLine(rowLine)) break;
                    rows.push(splitTableCells(rowLine));
                    i++;
                }
                let tableHtml = '<div class="md-table-wrap"><table class="md-table"><thead><tr>';
                headers.forEach(h => {
                    tableHtml += '<th>' + formatInlineRich(h) + '</th>';
                });
                tableHtml += '</tr></thead><tbody>';
                rows.forEach(r => {
                    tableHtml += '<tr>';
                    for (let c = 0; c < headers.length; c++) {
                        tableHtml += '<td>' + formatInlineRich(r[c] || '') + '</td>';
                    }
                    tableHtml += '</tr>';
                });
                tableHtml += '</tbody></table></div>';
                out.push(tableHtml);
                continue;
            }

            // Blockquote
            if (trimmed.startsWith('>')) {
                const quoteLines = [];
                while (i < lines.length && lines[i].trim().startsWith('>')) {
                    quoteLines.push(lines[i].trim().replace(/^>\s?/, ''));
                    i++;
                }
                out.push('<blockquote>' + quoteLines.map(formatInlineRich).join('<br>') + '</blockquote>');
                continue;
            }

            // Headings ## / ###
            if (trimmed.startsWith('## ')) {
                out.push('<h2>' + formatInlineRich(trimmed.slice(3)) + '</h2>');
                i++;
                continue;
            }
            if (trimmed.startsWith('### ')) {
                out.push('<h3>' + formatInlineRich(trimmed.slice(4)) + '</h3>');
                i++;
                continue;
            }

            // Unordered list
            if (/^[-•*]\s+/.test(trimmed)) {
                out.push('<ul>');
                while (i < lines.length && /^[-•*]\s+/.test(lines[i].trim())) {
                    out.push('<li>' + formatInlineRich(lines[i].trim().replace(/^[-•*]\s+/, '')) + '</li>');
                    i++;
                }
                out.push('</ul>');
                continue;
            }

            // Ordered list
            if (/^\d+\.\s+/.test(trimmed)) {
                out.push('<ol>');
                while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
                    out.push('<li>' + formatInlineRich(lines[i].trim().replace(/^\d+\.\s+/, '')) + '</li>');
                    i++;
                }
                out.push('</ol>');
                continue;
            }

            out.push('<p>' + formatInlineRich(trimmed) + '</p>');
            i++;
        }

        let finalHtml = out.join('');
        blockTokens.forEach(tok => {
            finalHtml = finalHtml.split(tok.key).join(tok.html);
        });
        return finalHtml;
    }

    // ── Structured Metadata Marker Extraction (Followups & Action Cards) ──
    function stripStreamingMarkers(raw) {
        let s = String(raw || '');
        s = s.replace(/<!--FOLLOWUPS:[\s\S]*?-->/g, '');
        s = s.replace(/<!--ACTION:[\s\S]*?-->/g, '');
        const trailingIdx = s.lastIndexOf('<!--');
        if (trailingIdx !== -1 && s.indexOf('-->', trailingIdx) === -1) {
            s = s.slice(0, trailingIdx);
        }
        return s.trimEnd();
    }

    function extractCopilotMetadata(rawText) {
        let clean = String(rawText || '');
        let followups = [];
        let action = null;

        clean = clean.replace(/<!--FOLLOWUPS:([\s\S]*?)-->/g, (_, jsonStr) => {
            try {
                const parsed = JSON.parse(jsonStr.trim());
                if (Array.isArray(parsed)) {
                    followups = parsed.map(x => String(x || '').trim()).filter(Boolean).slice(0, 4);
                }
            } catch (e) {}
            return '';
        });

        clean = clean.replace(/<!--ACTION:([\s\S]*?)-->/g, (_, jsonStr) => {
            try {
                const parsed = JSON.parse(jsonStr.trim());
                if (parsed && typeof parsed === 'object' && parsed.type) {
                    action = parsed;
                }
            } catch (e) {}
            return '';
        });

        return {
            cleanText: clean.trim(),
            followups,
            action
        };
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

    function readHistoryItems() {
        try {
            const raw = localStorage.getItem(storageKey) || sessionStorage.getItem(storageKey);
            if (!raw) return [];
            const items = JSON.parse(raw);
            return Array.isArray(items) ? items : [];
        } catch (e) {
            return [];
        }
    }

    function loadSavedMessages() {
        const items = readHistoryItems();
        if (items.length > 0) {
            if (welcomeHint && welcomeHint.parentNode) welcomeHint.remove();
            items.forEach(item => appendBubbleDOM(
                item.role,
                item.text,
                item.recommendations,
                item.followups,
                item.action,
                item.promptText
            ));
        }
    }

    function saveMessageToHistory(role, text, recommendations, followups, action, promptText) {
        try {
            const items = readHistoryItems();
            items.push({
                role,
                text,
                recommendations: recommendations || [],
                followups: followups || [],
                action: action || null,
                promptText: promptText || null
            });
            localStorage.setItem(storageKey, JSON.stringify(items.slice(-30)));
        } catch (e) {}
    }

    initPageQuickPrompts();
    loadSavedMessages();
    try {
        const savedWidth = parseInt(localStorage.getItem(widthStateKey) || '', 10);
        if (!Number.isNaN(savedWidth)) {
            applyDockWidth(savedWidth, false);
        }
        if (localStorage.getItem(dockStateKey) === '1') {
            drawer.classList.add('docked');
        }
        if (sessionStorage.getItem(fullscreenStateKey) === '1') {
            drawer.classList.add('fullscreen');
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
            if (!activeAbortController) {
                sendMessage();
            }
        }
    });

    sendBtn.addEventListener('click', () => {
        if (activeAbortController) {
            userAbortedStream = true;
            activeAbortController.abort();
            return;
        }
        sendMessage();
    });

    function setStreamingButtonState(streaming) {
        if (!sendBtn) return;
        sendBtn.classList.toggle('is-streaming', streaming);
        sendBtn.textContent = streaming ? 'Stop' : 'Send';
        sendBtn.disabled = false;
    }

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

    function sendMessageWithText(text) {
        if (activeAbortController) return;
        input.value = text;
        input.dispatchEvent(new Event('input', { bubbles: true }));
        sendMessage();
    }

    async function sendMessage(overridePrompt) {
        if (activeAbortController) return;
        const text = (typeof overridePrompt === 'string' ? overridePrompt : input.value).trim();
        if (!text) {
            input.classList.add('invalid');
            validationMsg.textContent = 'Please enter a message before sending.';
            input.focus();
            return;
        }

        input.classList.remove('invalid');
        validationMsg.textContent = '';
        if (welcomeHint && welcomeHint.parentNode) welcomeHint.remove();

        // Capture prior turns BEFORE appending the new user turn
        const priorTurns = readHistoryItems()
            .slice(-12)
            .filter(item => item && item.text)
            .map(item => ({
                role: item.role === 'ai' ? 'model' : 'user',
                text: item.text
            }));

        appendBubble('user', text);
        if (typeof overridePrompt !== 'string') {
            input.value = '';
            input.style.height = 'auto';
        }

        userAbortedStream = false;
        activeAbortController = new AbortController();
        setStreamingButtonState(true);

        const typingRow = appendSkeletonIndicator();
        const formData = new FormData();
        formData.append('message', text);
        formData.append('page', window.location.pathname);
        if (priorTurns.length > 0) {
            formData.append('history', JSON.stringify(priorTurns));
        }

        if (typeof window.getPageCopilotContext === 'function') {
            try {
                const ctx = window.getPageCopilotContext();
                if (ctx) formData.append('context', ctx);
            } catch (e) {}
        }

        const headers = window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {};
        let liveRow = null;
        let liveBubble = null;
        let liveMd = null;
        let accumulatedText = '';
        let recommendations = [];

        const ensureLiveBubble = () => {
            if (liveRow) return;
            typingRow.remove();
            liveRow = document.createElement('div');
            liveRow.className = 'msg-row ai';

            const av = document.createElement('div');
            av.className = 'avatar ai-av';
            av.textContent = 'AI';

            liveBubble = document.createElement('div');
            liveBubble.className = 'bubble';

            liveMd = document.createElement('div');
            liveMd.className = 'md-body';
            liveBubble.appendChild(liveMd);

            liveRow.appendChild(av);
            liveRow.appendChild(liveBubble);
            chatWindow.appendChild(liveRow);
        };

        const isNearBottom = () => (chatWindow.scrollHeight - chatWindow.scrollTop - chatWindow.clientHeight) < 80;

        try {
            const res = await fetch('/dashboard/chat/stream', {
                method: 'POST',
                headers,
                body: formData,
                signal: activeAbortController.signal
            });

            if (res.status === 401) {
                window.location.href = '/login';
                return;
            }

            const contentType = (res.headers.get('content-type') || '').toLowerCase();
            if (!res.ok || !res.body || !contentType.includes('text/event-stream')) {
                throw new Error('SSE unavailable');
            }

            const reader = res.body.getReader();
            const decoder = new TextDecoder('utf-8');
            let buffer = '';

            const processEventBlock = (block) => {
                if (!block.trim()) return;
                let eventName = 'message';
                const dataLines = [];
                block.split(/\r?\n/).forEach(line => {
                    if (line.startsWith('event:')) {
                        eventName = line.slice(6).trim();
                    } else if (line.startsWith('data:')) {
                        dataLines.push(line.slice(5).trim());
                    }
                });
                const payloadRaw = dataLines.join('\n');
                if (!payloadRaw) return;
                let payload;
                try {
                    payload = JSON.parse(payloadRaw);
                } catch (e) {
                    return;
                }

                if (eventName === 'chunk' && payload.text) {
                    const shouldScroll = isNearBottom();
                    ensureLiveBubble();
                    accumulatedText += payload.text;
                    liveMd.innerHTML = renderMarkdownSafe(stripStreamingMarkers(accumulatedText))
                        + '<span class="streaming-cursor" aria-hidden="true"></span>';
                    if (shouldScroll) {
                        chatWindow.scrollTop = chatWindow.scrollHeight;
                    }
                } else if (eventName === 'done') {
                    if (Array.isArray(payload.recommendations)) {
                        recommendations = payload.recommendations;
                    }
                }
            };

            while (true) {
                const { value, done } = await reader.read();
                if (value) {
                    buffer += decoder.decode(value, { stream: true });
                    const parts = buffer.split(/\r?\n\r?\n/);
                    buffer = parts.pop() || '';
                    parts.forEach(processEventBlock);
                }
                if (done) {
                    buffer += decoder.decode();
                    if (buffer.trim()) {
                        processEventBlock(buffer);
                    }
                    break;
                }
            }

            if (!accumulatedText) {
                typingRow.remove();
                appendBubble('ai', 'Could not generate a response. Please try again.', recommendations, [], null, text);
            } else {
                ensureLiveBubble();
                finalizeLiveAiBubble(liveBubble, liveMd, accumulatedText, recommendations, text);
            }
        } catch (streamErr) {
            if (userAbortedStream) {
                typingRow.remove();
                if (liveRow && accumulatedText) {
                    finalizeLiveAiBubble(liveBubble, liveMd, accumulatedText, recommendations, text);
                }
            } else if (liveRow && accumulatedText) {
                finalizeLiveAiBubble(liveBubble, liveMd, accumulatedText, recommendations, text);
            } else {
                try {
                    const fallbackRes = await fetch('/dashboard/chat', {
                        method: 'POST',
                        headers,
                        body: formData
                    });
                    if (fallbackRes.status === 401) {
                        window.location.href = '/login';
                        return;
                    }
                    const data = await fallbackRes.json();
                    typingRow.remove();
                    if (data && data.reply) {
                        const parsed = extractCopilotMetadata(data.reply);
                        appendBubble('ai', parsed.cleanText, data.recommendations, parsed.followups, parsed.action, text);
                    } else {
                        appendBubble('ai', (data && data.error) || 'Unexpected error. Please try again.', [], [], null, text);
                    }
                } catch (e) {
                    typingRow.remove();
                    appendBubble('ai', 'Could not reach the advisor right now. Check your connection and try again.', [], [], null, text);
                }
            }
        } finally {
            activeAbortController = null;
            userAbortedStream = false;
            setStreamingButtonState(false);
            input.focus();
        }
    }

    function finalizeLiveAiBubble(liveBubble, liveMd, rawAccumulatedText, recommendations, promptText) {
        const parsed = extractCopilotMetadata(rawAccumulatedText);
        liveMd.innerHTML = renderMarkdownSafe(parsed.cleanText);
        renderRecommendationsIntoBubble(liveBubble, recommendations);
        renderActionCardIntoBubble(liveBubble, parsed.action);
        renderFollowupsIntoBubble(liveBubble, parsed.followups);
        renderMessageActionsIntoBubble(liveBubble, parsed.cleanText, promptText);
        saveMessageToHistory('ai', parsed.cleanText, recommendations, parsed.followups, parsed.action, promptText);
        chatWindow.scrollTop = chatWindow.scrollHeight;
    }

    function appendBubble(role, text, recommendations, followups, action, promptText) {
        saveMessageToHistory(role, text, recommendations, followups, action, promptText);
        return appendBubbleDOM(role, text, recommendations, followups, action, promptText);
    }

    function renderRecommendationsIntoBubble(bubble, recommendations) {
        if (!bubble || !Array.isArray(recommendations) || recommendations.length === 0) {
            return;
        }
        const recList = document.createElement('div');
        recList.className = 'copilot-rec-list';

        const addableIds = recommendations.filter(r => !r.inCart && r.courseId).map(r => r.courseId);
        const addButtons = [];

        if (addableIds.length > 1) {
            const addAllBtn = document.createElement('button');
            addAllBtn.type = 'button';
            addAllBtn.className = 'copilot-rec-add-all-btn';
            addAllBtn.textContent = '+ Add All ' + addableIds.length + ' Courses to Cart';
            addAllBtn.addEventListener('click', async () => {
                addAllBtn.disabled = true;
                addAllBtn.textContent = 'Adding courses…';
                try {
                    const res = await fetch('/planner/cart/add-batch', {
                        method: 'POST',
                        headers: Object.assign(
                            { 'Content-Type': 'application/json' },
                            window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
                        ),
                        body: JSON.stringify({ courseIds: addableIds })
                    });
                    const body = await res.json().catch(() => ({}));
                    if (!res.ok) {
                        addAllBtn.disabled = false;
                        addAllBtn.textContent = '+ Add All ' + addableIds.length + ' Courses to Cart';
                        if (window.showToast) window.showToast(body.error || 'Could not add courses to cart.', 'error');
                        return;
                    }
                    const addedCodes = Array.isArray(body.addedCodes) ? body.addedCodes : [];
                    addAllBtn.textContent = 'Added ' + addedCodes.length + ' Course(s) to Cart ✓';
                    addButtons.forEach(item => {
                        if (addedCodes.includes(item.code)) {
                            item.btn.disabled = true;
                            item.btn.textContent = 'In Cart ✓';
                        }
                    });
                    if (window.showToast) {
                        window.showToast('Added ' + addedCodes.length + ' course(s) to your semester cart.', 'success');
                    }
                    if (typeof window.refreshCart === 'function') {
                        window.refreshCart();
                    }
                } catch (e) {
                    addAllBtn.disabled = false;
                    addAllBtn.textContent = '+ Add All ' + addableIds.length + ' Courses to Cart';
                    if (window.showToast) window.showToast('Network error while adding courses.', 'error');
                }
            });
            recList.appendChild(addAllBtn);
        }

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
            addButtons.push({ code: rec.code, btn: addBtn });

            card.appendChild(header);
            card.appendChild(reason);
            card.appendChild(addBtn);
            recList.appendChild(card);
        });
        bubble.appendChild(recList);
    }

    function renderFollowupsIntoBubble(bubble, followups) {
        if (!bubble || !Array.isArray(followups) || followups.length === 0) {
            return;
        }
        const wrap = document.createElement('div');
        wrap.className = 'copilot-followups';
        followups.forEach(text => {
            const chip = document.createElement('button');
            chip.type = 'button';
            chip.className = 'copilot-followup-chip';
            chip.textContent = text;
            chip.addEventListener('click', () => sendMessageWithText(text));
            wrap.appendChild(chip);
        });
        bubble.appendChild(wrap);
    }

    function renderMessageActionsIntoBubble(bubble, cleanText, promptText) {
        if (!bubble) return;
        const bar = document.createElement('div');
        bar.className = 'msg-actions';

        const copyBtn = document.createElement('button');
        copyBtn.type = 'button';
        copyBtn.className = 'msg-action-btn';
        copyBtn.textContent = 'Copy';
        copyBtn.addEventListener('click', () => {
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(cleanText || '').then(() => {
                    copyBtn.textContent = 'Copied ✓';
                    setTimeout(() => { copyBtn.textContent = 'Copy'; }, 1500);
                }).catch(() => {});
            }
        });
        bar.appendChild(copyBtn);

        if (promptText) {
            const regenBtn = document.createElement('button');
            regenBtn.type = 'button';
            regenBtn.className = 'msg-action-btn';
            regenBtn.textContent = 'Regenerate';
            regenBtn.addEventListener('click', () => sendMessage(promptText));
            bar.appendChild(regenBtn);
        }

        bubble.appendChild(bar);
    }

    function renderActionCardIntoBubble(bubble, action) {
        if (!bubble || !action || !action.type) return;
        const type = String(action.type).toUpperCase();

        if (type === 'CUSTOM_ROADMAP') {
            renderCustomRoadmapActionCard(bubble, action);
        } else if (type === 'SIMULATE_GPA') {
            renderSimulateGpaActionCard(bubble, action);
        } else if (type === 'SAVE_DRAFT') {
            renderSaveDraftActionCard(bubble, action);
        }
    }

    function renderCustomRoadmapActionCard(bubble, action) {
        const card = document.createElement('div');
        card.className = 'copilot-action-card';
        const title = action.title || 'Custom AI Roadmap';
        const goal = action.goal || 'Personalized 8-semester plan';

        card.innerHTML = `
            <div class="copilot-action-header">
                <strong>${esc(title)}</strong>
                <span class="copilot-action-badge">Validating…</span>
            </div>
            <div class="copilot-rec-reason">${esc(goal)}</div>
            <div class="copilot-action-preview-grid"><div class="skeleton-line" style="width:90%"></div></div>
            <div class="copilot-action-btn-row"></div>
        `;
        bubble.appendChild(card);

        const badge = card.querySelector('.copilot-action-badge');
        const grid = card.querySelector('.copilot-action-preview-grid');
        const btnRow = card.querySelector('.copilot-action-btn-row');

        fetch('/planner/roadmap/custom-ai/preview', {
            method: 'POST',
            headers: Object.assign(
                { 'Content-Type': 'application/json' },
                window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
            ),
            body: JSON.stringify({ title, goal })
        })
            .then(res => res.json().then(body => ({ ok: res.ok, body })))
            .then(({ ok, body }) => {
                if (!ok || !body || !Array.isArray(body.semesters)) {
                    badge.className = 'copilot-action-badge warn';
                    badge.textContent = 'Preview failed';
                    grid.textContent = (body && body.error) || 'Could not validate custom roadmap.';
                    return;
                }
                const conflictCount = (body.seasonConflictCount || 0) + (body.prerequisiteConflictCount || 0);
                badge.className = 'copilot-action-badge' + (conflictCount > 0 ? ' warn' : '');
                badge.textContent = conflictCount === 0
                    ? '0 Conflicts · ' + body.movedCourseCount + ' moved'
                    : conflictCount + ' Conflict(s)';

                grid.innerHTML = body.semesters.map(sem => {
                    const tag = (sem.movedInCodes && sem.movedInCodes.length > 0)
                        ? ' (' + sem.movedInCodes.length + ' adjusted)'
                        : '';
                    return `<div class="copilot-action-sem-row">
                        <span><strong>Sem ${sem.semester}</strong> (${esc(sem.season)})${esc(tag)}</span>
                        <span class="mono">${sem.credits} ECTS · ${sem.courseCodes ? sem.courseCodes.length : 0} courses</span>
                    </div>`;
                }).join('');

                const applyBtn = document.createElement('button');
                applyBtn.type = 'button';
                applyBtn.className = 'copilot-action-primary-btn';
                applyBtn.textContent = 'Apply to Roadmap';
                applyBtn.addEventListener('click', async () => {
                    applyBtn.disabled = true;
                    applyBtn.textContent = 'Applying…';
                    try {
                        const applyRes = await fetch('/planner/roadmap/custom-ai/apply', {
                            method: 'POST',
                            headers: Object.assign(
                                { 'Content-Type': 'application/json' },
                                window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
                            ),
                            body: JSON.stringify({
                                title: body.title,
                                goal: body.goal,
                                placements: body.placementsByCourseId
                            })
                        });
                        const board = await applyRes.json().catch(() => ({}));
                        if (!applyRes.ok) {
                            applyBtn.disabled = false;
                            applyBtn.textContent = 'Apply to Roadmap';
                            if (window.showToast) window.showToast(board.error || 'Could not apply roadmap.', 'error');
                            return;
                        }
                        applyBtn.textContent = 'Applied to Roadmap ✓';
                        if (typeof window.applyExternalRoadmapBoard === 'function') {
                            window.applyExternalRoadmapBoard(board);
                        }
                        if (window.showToast) {
                            window.showToast('Custom AI roadmap applied! You can review or Reset anytime in Course Planner.', 'success');
                        }
                    } catch (e) {
                        applyBtn.disabled = false;
                        applyBtn.textContent = 'Apply to Roadmap';
                    }
                });

                const adjustBtn = document.createElement('button');
                adjustBtn.type = 'button';
                adjustBtn.className = 'copilot-action-secondary-btn';
                adjustBtn.textContent = 'Adjust Goals';
                adjustBtn.addEventListener('click', () => {
                    input.value = 'Adjust the custom roadmap: ';
                    input.focus();
                });

                btnRow.appendChild(applyBtn);
                btnRow.appendChild(adjustBtn);
            })
            .catch(() => {
                badge.className = 'copilot-action-badge warn';
                badge.textContent = 'Unavailable';
                grid.textContent = 'Network error while generating roadmap preview.';
            });
    }

    function renderSimulateGpaActionCard(bubble, action) {
        if (!action.grades || typeof action.grades !== 'object') return;
        const card = document.createElement('div');
        card.className = 'copilot-action-card';
        card.innerHTML = `
            <div class="copilot-action-header">
                <strong>${esc(action.summary || 'Verified GPA Simulation')}</strong>
                <span class="copilot-action-badge">Calculating…</span>
            </div>
            <div class="copilot-action-preview-grid"><div class="skeleton-line" style="width:85%"></div></div>
            <div class="copilot-action-btn-row">
                <a class="copilot-action-secondary-btn" href="/gpa">Open GPA Planner →</a>
            </div>
        `;
        bubble.appendChild(card);

        const badge = card.querySelector('.copilot-action-badge');
        const grid = card.querySelector('.copilot-action-preview-grid');

        fetch('/api/copilot/simulate-gpa', {
            method: 'POST',
            headers: Object.assign(
                { 'Content-Type': 'application/json' },
                window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
            ),
            body: JSON.stringify({ grades: action.grades })
        })
            .then(res => res.json().then(body => ({ ok: res.ok, body })))
            .then(({ ok, body }) => {
                if (!ok || !body) {
                    badge.className = 'copilot-action-badge warn';
                    badge.textContent = 'Error';
                    grid.textContent = (body && body.error) || 'Could not simulate GPA.';
                    return;
                }
                const deltaSign = body.delta >= 0 ? '+' : '';
                badge.className = 'copilot-action-badge' + (body.scholarshipSafe ? '' : ' warn');
                badge.textContent = Number(body.currentGpa).toFixed(2) + ' → ' + Number(body.projectedGpa).toFixed(2)
                    + ' (' + deltaSign + Number(body.delta).toFixed(2) + ')';

                const rows = Array.isArray(body.simulatedCourses) ? body.simulatedCourses : [];
                grid.innerHTML = rows.map(r => `<div class="copilot-action-sem-row">
                    <span><strong>${esc(r.code)}</strong>${r.retake ? ' (Retake)' : ''}</span>
                    <span class="mono">${esc(r.grade)} (${esc(r.points)}) · ${r.credits} ECTS</span>
                </div>`).join('')
                    + `<div class="copilot-action-sem-row">
                        <span><strong>Scholarship (≥ 3.00)</strong></span>
                        <span>${body.scholarshipSafe ? 'Protected ✓' : 'Below 3.00 ⚠'}</span>
                    </div>`;
            })
            .catch(() => {
                badge.className = 'copilot-action-badge warn';
                badge.textContent = 'Unavailable';
                grid.textContent = 'Network error while verifying GPA simulation.';
            });
    }

    function renderSaveDraftActionCard(bubble, action) {
        const card = document.createElement('div');
        card.className = 'copilot-action-card';
        const initialName = action.draftName || 'AI Recommended Plan';
        card.innerHTML = `
            <div class="copilot-action-header">
                <strong>Save Current Plan Draft</strong>
            </div>
            <div class="copilot-action-btn-row">
                <input type="text" class="copilot-input copilot-draft-name-input" value="${esc(initialName)}" style="flex:1;min-width:140px;">
                <button type="button" class="copilot-action-primary-btn">Save Draft</button>
            </div>
        `;
        bubble.appendChild(card);

        const nameInput = card.querySelector('.copilot-draft-name-input');
        const saveBtn = card.querySelector('.copilot-action-primary-btn');
        saveBtn.addEventListener('click', async () => {
            const name = nameInput.value.trim();
            if (!name) return;
            saveBtn.disabled = true;
            saveBtn.textContent = 'Saving…';
            try {
                const res = await fetch('/planner/drafts/save?name=' + encodeURIComponent(name), {
                    method: 'POST',
                    headers: window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {}
                });
                const body = await res.json().catch(() => ({}));
                if (!res.ok) {
                    saveBtn.disabled = false;
                    saveBtn.textContent = 'Save Draft';
                    if (window.showToast) window.showToast(body.error || 'Could not save draft.', 'error');
                    return;
                }
                saveBtn.textContent = 'Saved ✓';
                if (window.showToast) window.showToast('Saved plan draft "' + name + '".', 'success');
            } catch (e) {
                saveBtn.disabled = false;
                saveBtn.textContent = 'Save Draft';
            }
        });
    }

    function appendBubbleDOM(role, text, recommendations, followups, action, promptText) {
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
            const parsed = extractCopilotMetadata(text);
            const effectiveFollowups = (Array.isArray(followups) && followups.length > 0) ? followups : parsed.followups;
            const effectiveAction = action || parsed.action;

            md.innerHTML = renderMarkdownSafe(parsed.cleanText);
            bubble.appendChild(md);
            renderRecommendationsIntoBubble(bubble, recommendations);
            renderActionCardIntoBubble(bubble, effectiveAction);
            renderFollowupsIntoBubble(bubble, effectiveFollowups);
            renderMessageActionsIntoBubble(bubble, parsed.cleanText, promptText);
        } else {
            bubble.textContent = text;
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
        skel.innerHTML = '<div class="copilot-skeleton-label">Analyzing transcript, roadmap &amp; prerequisites…</div>'
            + '<div class="skeleton-line" style="width: 92%;"></div>'
            + '<div class="skeleton-line" style="width: 74%;"></div>';

        row.appendChild(av);
        row.appendChild(skel);
        chatWindow.appendChild(row);
        chatWindow.scrollTop = chatWindow.scrollHeight;
        return row;
    }

    // ── Multi-Mode Switcher (Chat / Syllabus PDF / Job Match) ──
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
                    syllabusResultArea.innerHTML = `<div class="syllabus-result-card">${esc(data.error || 'Analysis failed.')}</div>`;
                } else {
                    const stackHtml = (data.techStack || []).map(s => `<span class="skill-chip">${esc(s)}</span>`).join('');
                    const savedBadge = data.matchedCourseCode
                        ? `<span class="syllabus-saved-pill">Saved to ${esc(data.matchedCourseCode)} Details ✓</span>`
                        : '';
                    syllabusResultArea.innerHTML = `
                        <div class="syllabus-result-card">
                            <div style="display:flex;justify-content:space-between;align-items:center;gap:0.4rem;">
                                <strong>${esc(data.courseTitle)}</strong>
                                <span class="copilot-engine-tag">${esc(data.engineUsed)}</span>
                            </div>
                            ${savedBadge}
                            <div class="tool-metrics-row">
                                <div class="tool-metric-pill"><strong>~${data.estimatedWeeklyHours}h</strong><span>Weekly Load</span></div>
                                <div class="tool-metric-pill"><strong>${data.estimatedDifficulty}/5</strong><span>Difficulty</span></div>
                                <div class="tool-metric-pill"><strong>${data.careerRelevanceScore}%</strong><span>Career Fit</span></div>
                            </div>
                            <div class="skill-chips-wrap">${stackHtml}</div>
                            <div><strong>Workload:</strong> ${esc(data.workloadSummary)}</div>
                            <div><strong>Career Fit:</strong> ${esc(data.careerFitSummary)}</div>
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
                    jobResultArea.innerHTML = `<div class="job-match-card">${esc(data.error || 'Could not match job skills.')}</div>`;
                } else {
                    const chips = (data.extractedSkills || []).map(s => `<span class="skill-chip">${esc(s)}</span>`).join('');
                    let html = `<div class="job-match-card">
                        <div class="copilot-engine-tag">${esc(data.engineUsed)}</div>
                        <div>${esc(data.summary)}</div>
                        <div class="skill-chips-wrap">${chips}</div>
                    </div>`;
                    (data.matchedCourses || []).forEach(c => {
                        const disabled = c.inCart || c.completed || !c.prerequisitesMet;
                        const label = c.completed ? 'Completed' : (c.inCart ? 'In Cart ✓' : (c.prerequisitesMet ? '+ Add to Cart' : 'Prereqs Pending'));
                        html += `<div class="copilot-rec-card">
                            <div class="copilot-rec-header">
                                <span class="copilot-rec-title">${esc(c.code)} — ${esc(c.name)}</span>
                                <span class="copilot-rec-meta">${c.relevanceScore}% fit · ${c.credits} ECTS</span>
                            </div>
                            <div class="copilot-rec-reason">${esc(c.reason)}</div>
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
