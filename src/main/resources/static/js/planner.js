/* Course Planner Workspace JS: Cart, Catalog Filters, Interactive Prerequisite DAG, Year-Grouped Roadmap, Drafts */
const plannerStateEl = document.getElementById('planner-state');
let maxCreditsLimit = plannerStateEl && plannerStateEl.dataset.maxCredits ? Number(plannerStateEl.dataset.maxCredits) : 40;
let currentFormattedCodes = plannerStateEl ? (plannerStateEl.dataset.formattedCodes || '') : '';
const studentCompletedCodes = new Set(
    plannerStateEl
        ? Array.from(plannerStateEl.querySelectorAll('.js-completed-code')).map(el => el.dataset.code).filter(Boolean)
        : []
);

let lastInspectedCourseDetail = null;

function renderCart(cart) {
    maxCreditsLimit = cart.maxCredits;

    document.getElementById('current-credits').textContent = cart.totalCredits;
    document.getElementById('max-credits').textContent = cart.maxCredits;
    updateCartEffortPill(cart.items || []);

    const badge = document.getElementById('workload-badge');
    badge.textContent = cart.workloadState;
    badge.className = 'workload-badge state-' + cart.workloadState.toLowerCase();

    const bar = document.getElementById('progress-bar');
    const pct = cart.maxCredits > 0 ? Math.min(100, (cart.totalCredits * 100) / cart.maxCredits) : 0;
    bar.style.width = pct + '%';
    bar.className = 'progress-bar bar-' + cart.workloadColor;

    const enrollBtn = document.getElementById('btn-enroll-cart');
    if (enrollBtn) {
        enrollBtn.disabled = cart.empty || !cart.items || cart.items.length === 0;
    }

    const limitWarningBox = document.getElementById('credit-limit-warning');
    const limitWarningMsg = document.getElementById('credit-limit-warning-msg');
    const creditCounter = document.getElementById('credit-counter');

    const isExceeded = cart.exceedsLimit || (cart.totalCredits > cart.maxCredits);
    if (isExceeded) {
        const excess = cart.excessCredits || (cart.totalCredits - cart.maxCredits);
        const msg = cart.limitWarning ||
            `Credit limit exceeded: You have selected ${cart.totalCredits} ECTS, which exceeds the maximum limit of ${cart.maxCredits} ECTS by ${excess} ECTS.`;
        if (limitWarningMsg) limitWarningMsg.textContent = msg;
        if (limitWarningBox) limitWarningBox.style.display = 'flex';
        if (creditCounter) creditCounter.classList.add('limit-exceeded');
    } else {
        if (limitWarningBox) limitWarningBox.style.display = 'none';
        if (creditCounter) creditCounter.classList.remove('limit-exceeded');
    }

    // Update catalog In Cart state & strict prerequisite badges (completed-only)
    const inCartIds = new Set(cart.items ? cart.items.map(i => String(i.courseId)) : []);
    document.querySelectorAll('.catalog-item').forEach(item => {
        const itemCourseId = item.getAttribute('data-course-id');
        const isEnrolled = item.getAttribute('data-enrolled') === 'true';
        const isCompleted = item.getAttribute('data-completed') === 'true';
        const existingBtn = item.querySelector('.btn-add');
        const existingCartBadge = item.querySelector('.badge-in-cart');
        if (!isEnrolled) {
            if (inCartIds.has(String(itemCourseId))) {
                if (existingBtn) {
                    existingBtn.outerHTML = '<span class="badge-in-cart">In Cart</span>';
                }
            } else if (existingCartBadge) {
                if (isCompleted) {
                    existingCartBadge.outerHTML = `<button type="button" class="btn-add btn-retake" data-course-id="${itemCourseId}" onclick="addCourse(${itemCourseId})" title="Retake this completed course to improve your grade">Retake</button>`;
                } else {
                    existingCartBadge.outerHTML = `<button type="button" class="btn-add" data-course-id="${itemCourseId}" onclick="addCourse(${itemCourseId})">+ Add</button>`;
                }
            }
        }
    });
    filterCatalog();

    const placeholder = document.getElementById('cart-placeholder');
    const list = document.getElementById('cart-items-list');

    if (cart.empty || !cart.items || cart.items.length === 0) {
        placeholder.style.display = 'block';
        list.style.display = 'none';
        list.innerHTML = '';
    } else {
        placeholder.style.display = 'none';
        list.style.display = 'flex';
        list.innerHTML = '';

        cart.items.forEach(item => {
            const li = document.createElement('li');
            li.className = 'cart-item';
            li.id = 'cart-item-' + item.courseId;
            const creditsText = (item.credits !== null && item.credits !== undefined ? item.credits : 0) + ' ECTS';
            const retakeBadge = item.retake ? '<span class="badge-retake">Retake</span>' : '';

            li.innerHTML = `
                <div class="item-info">
                    <div class="item-code-credits">
                        <span class="course-code mono">${escapeHtml(item.code)}</span>
                        <span class="credit-tag tabular-nums">${creditsText}</span>
                        ${retakeBadge}
                    </div>
                    <span class="course-name">${escapeHtml(item.name)}</span>
                </div>
                <button type="button"
                        class="btn-remove"
                        data-course-id="${item.courseId}"
                        onclick="removeCourse(${item.courseId})"
                        aria-label="Remove course">×</button>
            `;
            list.appendChild(li);
        });
    }
}

function showAlert(msg) {
    const alertBox = document.getElementById('planner-alert');
    const msgSpan = document.getElementById('planner-alert-msg');
    if (alertBox && msgSpan) {
        msgSpan.textContent = msg;
        alertBox.style.display = 'flex';
        window.scrollTo({ top: 0, behavior: 'smooth' });
    }
}

function hideAlert() {
    const alertBox = document.getElementById('planner-alert');
    if (alertBox) alertBox.style.display = 'none';
}

function addCourse(courseId) {
    hideAlert();
    fetch('/planner/cart/add?courseId=' + encodeURIComponent(courseId), {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to add course.');
                return null;
            }
            return data;
        })
        .then(cart => {
            if (cart) {
                renderCart(cart);
                if (window.showToast) window.showToast('Course added to cart.', 'success');
            }
        })
        .catch(() => showAlert('An unexpected error occurred while adding the course.'));
}

function removeCourse(courseId) {
    hideAlert();
    fetch('/planner/cart/remove?courseId=' + encodeURIComponent(courseId), {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to remove course.');
                return null;
            }
            return data;
        })
        .then(cart => {
            if (cart) {
                renderCart(cart);
                if (window.showToast) window.showToast('Course removed from cart.', 'info');
            }
        })
        .catch(() => showAlert('An unexpected error occurred while removing the course.'));
}

function renderEnrolledCourses(enrolledCourses, enrolledCredits) {
    const listEl = document.getElementById('planner-enrolled-list');
    const emptyEl = document.getElementById('planner-enrolled-empty');
    const creditsPill = document.getElementById('planner-enrolled-credits');
    const returnBtn = document.getElementById('btn-return-to-cart');
    const completeSemBtn = document.getElementById('btn-complete-semester');

    const courses = Array.isArray(enrolledCourses) ? enrolledCourses : [];
    const totalCr = enrolledCredits !== undefined
        ? enrolledCredits
        : courses.reduce((sum, c) => sum + (c.credits || 0), 0);

    if (creditsPill) creditsPill.textContent = totalCr + ' ECTS';
    if (returnBtn) returnBtn.style.display = courses.length > 0 ? 'inline-flex' : 'none';
    if (completeSemBtn) completeSemBtn.style.display = courses.length > 0 ? 'inline-flex' : 'none';

    if (courses.length === 0) {
        if (emptyEl) emptyEl.style.display = 'block';
        if (listEl) {
            listEl.style.display = 'none';
            listEl.innerHTML = '';
        }
    } else {
        if (emptyEl) emptyEl.style.display = 'none';
        if (listEl) {
            listEl.style.display = 'flex';
            listEl.innerHTML = '';
            courses.forEach(c => {
                const li = document.createElement('li');
                li.className = 'cart-item';
                li.id = 'enrolled-item-' + c.id;
                li.setAttribute('data-course-id', String(c.id));
                li.setAttribute('data-course-code', c.code || '');
                li.setAttribute('data-course-name', c.name || '');
                li.setAttribute('data-credits', String(c.credits || 0));
                const crText = c.formattedCredits || ((c.credits || 0) + ' ECTS');
                const retakeBadge = c.retake ? '<span class="badge-retake">Retake</span>' : '';
                li.innerHTML = `
                    <div class="item-info">
                        <div class="item-code-credits">
                            <span class="course-code mono">${escapeHtml(c.code)}</span>
                            <span class="credit-tag tabular-nums">${escapeHtml(crText)}</span>
                            <span class="badge-enrolled">Enrolled</span>
                            ${retakeBadge}
                        </div>
                        <span class="course-name">${escapeHtml(c.name)}</span>
                    </div>
                    <div class="enrolled-actions-group">
                        <button type="button"
                                class="btn-pass-enrolled"
                                data-course-id="${c.id}"
                                data-course-code="${escapeHtml(c.code)}"
                                data-course-name="${escapeHtml(c.name)}"
                                onclick="openPassCourseModal(this.getAttribute('data-course-id'), this.getAttribute('data-course-code'), this.getAttribute('data-course-name'))"
                                title="Complete this course and record grade">Pass</button>
                        <button type="button"
                                class="btn-cancel-enrolled"
                                data-course-id="${c.id}"
                                onclick="cancelEnrolledCourse(${c.id})"
                                title="Drop enrolled course">Drop</button>
                    </div>
                `;
                listEl.appendChild(li);
            });
        }
    }

    const enrolledIdSet = new Set(courses.map(c => String(c.id)));
    document.querySelectorAll('.catalog-item').forEach(item => {
        const itemCourseId = String(item.getAttribute('data-course-id'));
        const isEnrolled = enrolledIdSet.has(itemCourseId);
        const isCompleted = item.getAttribute('data-completed') === 'true';
        item.setAttribute('data-enrolled', isEnrolled ? 'true' : 'false');

        const headerRow = item.querySelector('.item-code-credits');
        const enrolledBadge = headerRow ? headerRow.querySelector('.badge-enrolled') : null;
        if (isEnrolled && !enrolledBadge && headerRow) {
            const span = document.createElement('span');
            span.className = 'badge-enrolled';
            span.textContent = 'Enrolled';
            headerRow.appendChild(span);
        } else if (!isEnrolled && enrolledBadge) {
            enrolledBadge.remove();
        }

        const actionsBox = item.querySelector('.catalog-item-actions');
        if (!actionsBox) return;
        const cancelBtn = actionsBox.querySelector('.btn-cancel-enrolled');
        const addBtn = actionsBox.querySelector('.btn-add');
        const cartBadge = actionsBox.querySelector('.badge-in-cart');

        if (isEnrolled) {
            if (addBtn) addBtn.remove();
            if (cartBadge) cartBadge.remove();
            if (!cancelBtn) {
                const btn = document.createElement('button');
                btn.type = 'button';
                btn.className = 'btn-cancel-enrolled';
                btn.setAttribute('data-course-id', itemCourseId);
                btn.setAttribute('onclick', `cancelEnrolledCourse(${itemCourseId})`);
                btn.title = 'Drop enrolled course';
                btn.textContent = 'Drop';
                actionsBox.appendChild(btn);
            }
        } else if (cancelBtn) {
            if (isCompleted) {
                cancelBtn.outerHTML = `<button type="button" class="btn-add btn-retake" data-course-id="${itemCourseId}" onclick="addCourse(${itemCourseId})" title="Retake this completed course to improve your grade">Retake</button>`;
            } else {
                cancelBtn.outerHTML = `<button type="button" class="btn-add" data-course-id="${itemCourseId}" onclick="addCourse(${itemCourseId})">+ Add</button>`;
            }
        }
    });
}

function enrollCart() {
    hideAlert();
    fetch('/planner/cart/enroll', {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to confirm course enrollment.');
                return null;
            }
            return data;
        })
        .then(data => {
            if (data) {
                renderEnrolledCourses(data.enrolledCourses, data.enrolledCredits);
                if (data.cart) renderCart(data.cart);
                if (window.showToast) window.showToast('Enrollment confirmed!', 'success');
            }
        })
        .catch(() => showAlert('An unexpected error occurred while confirming courses.'));
}

function cancelEnrolledCourse(courseId) {
    const doCancel = () => {
        hideAlert();
        fetch('/planner/enrolled/cancel?courseId=' + encodeURIComponent(courseId), {
            method: 'POST',
            headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
        })
            .then(async res => {
                if (res.status === 401) {
                    window.location.href = '/login';
                    return null;
                }
                const data = await res.json().catch(() => ({}));
                if (!res.ok) {
                    showAlert(data.error || 'Failed to drop enrolled course.');
                    return null;
                }
                return data;
            })
            .then(data => {
                if (data) {
                    renderEnrolledCourses(data.enrolledCourses, data.enrolledCredits);
                    if (data.cart) renderCart(data.cart);
                    if (window.showToast) window.showToast('Enrolled course dropped.', 'info');
                }
            })
            .catch(() => showAlert('An unexpected error occurred while dropping the course.'));
    };

    if (typeof window.confirmAction === 'function') {
        window.confirmAction({
            title: 'Drop Enrolled Course',
            message: 'Are you sure you want to drop this course from your currently enrolled courses?',
            confirmLabel: 'Drop Course',
            danger: true,
            onConfirm: doCancel
        });
    } else {
        doCancel();
    }
}

function returnEnrolledToCart() {
    const doReturn = () => {
        hideAlert();
        fetch('/planner/enrolled/return-to-cart', {
            method: 'POST',
            headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
        })
            .then(async res => {
                if (res.status === 401) {
                    window.location.href = '/login';
                    return null;
                }
                const data = await res.json().catch(() => ({}));
                if (!res.ok) {
                    showAlert(data.error || 'Failed to return enrolled courses to cart.');
                    return null;
                }
                return data;
            })
            .then(data => {
                if (data) {
                    renderEnrolledCourses(data.enrolledCourses, data.enrolledCredits);
                    if (data.cart) renderCart(data.cart);
                    if (window.showToast) window.showToast('Enrolled courses moved back to your cart.', 'info');
                }
            })
            .catch(() => showAlert('An unexpected error occurred while returning courses to cart.'));
    };

    if (typeof window.confirmAction === 'function') {
        window.confirmAction({
            title: 'Edit Enrolled Selection',
            message: 'Move all currently enrolled courses back to your Semester Cart for editing?',
            confirmLabel: 'Move to Cart',
            danger: false,
            onConfirm: doReturn
        });
    } else {
        doReturn();
    }
}

let activeCatalogFilter = 'ALL';
let hideCompletedCourses = false;

function toggleCatalogDrawer(forceOpen) {
    const drawer = document.getElementById('catalog-drawer');
    const main = document.getElementById('planner-main');
    const toggleBtn = document.getElementById('btn-toggle-catalog-drawer');
    if (!drawer) return;

    const currentlyOpen = drawer.classList.contains('open') && !drawer.classList.contains('collapsed');
    const shouldOpen = typeof forceOpen === 'boolean' ? forceOpen : !currentlyOpen;

    drawer.classList.toggle('open', shouldOpen);
    drawer.classList.toggle('collapsed', !shouldOpen);
    if (main) main.classList.toggle('drawer-collapsed', !shouldOpen);
    if (toggleBtn) {
        toggleBtn.setAttribute('aria-expanded', String(shouldOpen));
        toggleBtn.classList.toggle('active', shouldOpen);
        toggleBtn.textContent = shouldOpen ? 'Hide Catalog' : 'Open Catalog';
    }
    if (shouldOpen) {
        const searchInput = document.getElementById('catalog-search');
        if (searchInput) searchInput.focus();
    }
}

function clearCatalogSearch() {
    const searchInput = document.getElementById('catalog-search');
    if (searchInput) {
        searchInput.value = '';
        searchInput.focus();
    }
    const seasonSelect = document.getElementById('catalog-season-filter');
    if (seasonSelect) seasonSelect.value = 'ALL';
    const difficultySelect = document.getElementById('catalog-difficulty-filter');
    if (difficultySelect) difficultySelect.value = 'ALL';
    filterCatalog();
}

function toggleHideCompleted(btn) {
    hideCompletedCourses = !hideCompletedCourses;
    const hideBtn = btn || document.getElementById('btn-hide-completed');
    if (hideBtn) {
        hideBtn.classList.toggle('active', hideCompletedCourses);
        hideBtn.setAttribute('aria-pressed', String(hideCompletedCourses));
    }
    if (activeCatalogFilter === 'UNCOMPLETED' && !hideCompletedCourses) {
        activeCatalogFilter = 'ALL';
        const allBtn = document.querySelector('.catalog-filters .filter-chip[data-filter="ALL"]');
        if (allBtn) allBtn.classList.add('active');
    }
    filterCatalog();
}

function setCatalogFilter(filter, btn) {
    if (filter === 'UNCOMPLETED') {
        toggleHideCompleted(btn);
        return;
    }
    activeCatalogFilter = filter;
    document.querySelectorAll('.catalog-filters .filter-chip').forEach(c => {
        if (c.getAttribute('data-filter') !== 'UNCOMPLETED') c.classList.remove('active');
    });
    if (btn) btn.classList.add('active');
    filterCatalog();
}

function filterCatalog() {
    const searchInput = document.getElementById('catalog-search');
    const clearBtn = document.getElementById('btn-clear-catalog-search');
    const countEl = document.getElementById('catalog-match-count');
    const emptyState = document.getElementById('catalog-empty-state');
    const seasonSelect = document.getElementById('catalog-season-filter');
    const difficultySelect = document.getElementById('catalog-difficulty-filter');
    const query = searchInput ? searchInput.value.trim().toLowerCase() : '';
    const selectedSeason = seasonSelect ? seasonSelect.value.toUpperCase() : 'ALL';
    const selectedDifficulty = difficultySelect ? difficultySelect.value : 'ALL';
    const hideCompleted = hideCompletedCourses || activeCatalogFilter === 'UNCOMPLETED';

    if (clearBtn) clearBtn.style.display = query ? 'inline-flex' : 'none';

    let visibleCount = 0;
    document.querySelectorAll('.catalog-item').forEach(item => {
        const codeRaw = item.getAttribute('data-course-code') || '';
        const code = codeRaw.toLowerCase();
        const codeUpper = codeRaw.trim().toUpperCase();
        const name = (item.getAttribute('data-course-name') || '').toLowerCase();
        const type = (item.getAttribute('data-course-type') || '').toUpperCase();
        const category = (item.getAttribute('data-course-category') || type).toUpperCase();
        const season = (item.getAttribute('data-course-season') || 'BOTH').toUpperCase();
        const difficulty = String(item.getAttribute('data-course-difficulty') || '');
        const completed = item.getAttribute('data-completed') === 'true'
            || item.classList.contains('is-completed')
            || Boolean(item.querySelector('.badge-completed'))
            || studentCompletedCodes.has(codeUpper);
        const prereqsMet = item.getAttribute('data-prereqs-met') === 'true';

        const matchesQuery = !query || code.includes(query) || name.includes(query);
        let matchesFilter = true;
        if (activeCatalogFilter === 'READY') matchesFilter = prereqsMet && !completed;
        else if (activeCatalogFilter === 'CORE') matchesFilter = category === 'CORE';
        else if (activeCatalogFilter === 'ELECTIVE') matchesFilter = category === 'ELECTIVE';
        else if (activeCatalogFilter === 'GENERAL') matchesFilter = category === 'GENERAL';

        const matchesCompletedVisibility = !hideCompleted || !completed;
        const matchesSeason = selectedSeason === 'ALL' || season === 'BOTH' || season === selectedSeason;
        const matchesDifficulty = selectedDifficulty === 'ALL' || difficulty === selectedDifficulty;

        const isVisible = matchesQuery && matchesFilter && matchesCompletedVisibility && matchesSeason && matchesDifficulty;
        item.classList.toggle('hidden-by-filter', !isVisible);
        item.hidden = !isVisible;
        item.style.display = isVisible ? 'flex' : 'none';
        if (isVisible) visibleCount++;
    });

    if (countEl) countEl.textContent = visibleCount + (visibleCount === 1 ? ' course' : ' courses');
    if (emptyState) emptyState.style.display = visibleCount === 0 ? 'block' : 'none';
}

function openCourseDetailModal(courseId) {
    const modal = document.getElementById('course-detail-modal');
    if (!modal || !courseId) return;

    fetch('/planner/courses/' + encodeURIComponent(courseId), {
        headers: { 'Accept': 'application/json' }
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to load course details.');
                return null;
            }
            return data;
        })
        .then(detail => {
            if (!detail) return;
            lastInspectedCourseDetail = detail;
            renderCourseDetailModal(detail);
            modal.style.display = 'flex';
        })
        .catch(() => showAlert('Unable to load course details right now.'));
}

function renderCourseDetailModal(detail) {
    document.getElementById('detail-course-code').textContent = detail.code || '';
    document.getElementById('detail-course-name').textContent = detail.name || '';
    document.getElementById('detail-course-credits').textContent = (detail.credits || 0) + ' ECTS';
    document.getElementById('detail-course-category').textContent = detail.category || detail.courseType || 'COURSE';
    document.getElementById('detail-course-season').textContent = detail.season || 'Fall & Spring';
    document.getElementById('detail-course-description').textContent = detail.description || 'No description available.';
    document.getElementById('detail-course-difficulty').textContent = detail.difficultyLabel || ((detail.difficulty || 3) + '/5');

    const diffBar = document.getElementById('detail-difficulty-bar');
    if (diffBar) {
        const pct = Math.min(100, Math.max(20, ((detail.difficulty || 3) * 20)));
        diffBar.style.width = pct + '%';
    }

    const recSemEl = document.getElementById('detail-recommended-semester');
    if (recSemEl) {
        recSemEl.textContent = detail.recommendedSemester ? ('Semester ' + detail.recommendedSemester) : 'Elective / Flexible';
    }

    const statusEl = document.getElementById('detail-course-status');
    if (statusEl) {
        if (detail.completed) statusEl.textContent = 'Completed';
        else if (detail.enrolled) statusEl.textContent = 'Currently Enrolled';
        else if (detail.inCart) statusEl.textContent = 'In Semester Cart';
        else if (detail.prerequisitesMet) statusEl.textContent = 'Prerequisites Satisfied';
        else statusEl.textContent = 'Missing: ' + (detail.missingSummary || 'Prerequisites');
    }

    renderPrerequisiteGraph(detail);

    const prereqChainEl = document.getElementById('detail-prereq-chain');
    if (prereqChainEl) {
        if (Array.isArray(detail.prerequisiteChain) && detail.prerequisiteChain.length > 0) {
            prereqChainEl.innerHTML = detail.prerequisiteChain
                .map(code => `<span class="detail-chain-pill">${escapeHtml(code)}</span>`)
                .join('<span class="detail-chain-arrow">→</span>')
                + `<span class="detail-chain-arrow">→</span><span class="detail-chain-pill current">${escapeHtml(detail.code)}</span>`;
        } else {
            prereqChainEl.innerHTML = '<span class="detail-empty-chain">No prerequisites required</span>';
        }
    }

    const unlocksEl = document.getElementById('detail-unlocks-chain');
    if (unlocksEl) {
        if (Array.isArray(detail.unlocksCourseCodes) && detail.unlocksCourseCodes.length > 0) {
            unlocksEl.innerHTML = detail.unlocksCourseCodes
                .map(code => `<span class="detail-chain-pill">${escapeHtml(code)}</span>`)
                .join('');
        } else {
            unlocksEl.innerHTML = '<span class="detail-empty-chain">No downstream dependent courses</span>';
        }
    }

    const syllabusSec = document.getElementById('detail-syllabus-section');
    const syllabusCard = document.getElementById('detail-syllabus-card');
    if (syllabusSec && syllabusCard) {
        const si = detail.syllabusInsight;
        if (si) {
            const stackHtml = (si.techStack || [])
                .map(s => `<span class="detail-chain-pill">${escapeHtml(s)}</span>`)
                .join('');
            syllabusCard.innerHTML = `
                <div class="detail-syllabus-metrics">
                    <span><strong>~${si.estimatedWeeklyHours}h</strong>/wk</span>
                    <span><strong>${si.estimatedDifficulty}/5</strong> AI Difficulty</span>
                    <span><strong>${si.careerRelevanceScore}%</strong> Career Fit</span>
                    <span class="detail-syllabus-file">${escapeHtml(si.fileName || '')}</span>
                </div>
                ${stackHtml ? `<div class="detail-chain-list">${stackHtml}</div>` : ''}
                <p class="detail-description"><strong>Workload:</strong> ${escapeHtml(si.workloadSummary || '')}</p>
                <p class="detail-description"><strong>Career Fit:</strong> ${escapeHtml(si.careerFitSummary || '')}</p>
            `;
            syllabusSec.style.display = 'flex';
        } else {
            syllabusCard.innerHTML = '';
            syllabusSec.style.display = 'none';
        }
    }

    const explainBtn = document.getElementById('detail-btn-explain');
    if (explainBtn) {
        explainBtn.onclick = () => {
            closeCourseDetailModal();
            if (window.openCopilotWithPrompt) {
                window.openCopilotWithPrompt('Explain course ' + detail.code, true);
            }
        };
    }

    const addBtn = document.getElementById('detail-btn-add-cart');
    if (addBtn) {
        if (detail.enrolled || detail.inCart) {
            addBtn.style.display = 'none';
        } else {
            addBtn.style.display = 'inline-flex';
            addBtn.textContent = detail.completed ? 'Retake Course' : '+ Add to Cart';
            addBtn.onclick = () => {
                closeCourseDetailModal();
                addCourse(detail.id);
            };
        }
    }
}

function openPassCourseModal(courseId, courseCode, courseName) {
    const modal = document.getElementById('pass-course-modal');
    if (!modal || !courseId) return;
    document.getElementById('pass-course-id').value = courseId;
    document.getElementById('pass-modal-title').textContent = (courseCode ? courseCode + ' — ' : '') + (courseName || 'Pass Course');
    modal.style.display = 'flex';
}

function closePassCourseModal() {
    const modal = document.getElementById('pass-course-modal');
    if (modal) modal.style.display = 'none';
}

function submitPassCourse() {
    const courseId = document.getElementById('pass-course-id')?.value;
    const letterGrade = document.getElementById('pass-letter-grade')?.value || 'A';
    const semesterTaken = document.getElementById('pass-semester-taken')?.value || 'Fall 2026';
    const btn = document.getElementById('btn-confirm-pass-course');
    if (!courseId) return;
    if (btn) btn.disabled = true;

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
            const data = await res.json().catch(() => ({}));
            if (!res.ok) { showAlert(data.error || 'Failed to record course completion.'); return null; }
            return data;
        })
        .then(data => {
            if (!data) return;
            closePassCourseModal();
            if (window.showToast) window.showToast(data.message || 'Course marked as completed!', 'success');
            setTimeout(() => window.location.reload(), 450);
        })
        .catch(() => showAlert('Network error while recording course completion.'))
        .finally(() => { if (btn) btn.disabled = false; });
}

function openCompleteSemesterModal() {
    const modal = document.getElementById('complete-semester-modal');
    const host = document.getElementById('complete-sem-courses-list');
    if (!modal || !host) return;

    const enrolledItems = Array.from(document.querySelectorAll('#planner-enrolled-list .cart-item'));
    if (enrolledItems.length === 0) return;

    const gradeOptions = ['A', 'A-', 'B+', 'B', 'B-', 'C+', 'C', 'C-', 'D+', 'D', 'P', 'FX', 'F']
        .map(g => `<option value="${g}">${g}</option>`).join('');

    host.innerHTML = enrolledItems.map(li => {
        const cid = li.getAttribute('data-course-id') || (li.id || '').replace('enrolled-item-', '');
        const code = li.getAttribute('data-course-code') || li.querySelector('.course-code')?.textContent || '';
        const name = li.getAttribute('data-course-name') || li.querySelector('.course-name')?.textContent || '';
        return `<div class="complete-sem-row">
            <div class="complete-sem-row-info">
                <strong class="course-code mono">${escapeHtml(code)}</strong>
                <span class="course-name">${escapeHtml(name)}</span>
            </div>
            <select class="catalog-select complete-sem-row-grade" data-course-id="${escapeHtml(cid)}" aria-label="Grade for ${escapeHtml(code)}">
                ${gradeOptions}
            </select>
        </div>`;
    }).join('');

    modal.style.display = 'flex';
}

function closeCompleteSemesterModal() {
    const modal = document.getElementById('complete-semester-modal');
    if (modal) modal.style.display = 'none';
}

function submitCompleteSemester() {
    const semesterTaken = document.getElementById('complete-sem-term')?.value || 'Fall 2026';
    const selects = Array.from(document.querySelectorAll('#complete-sem-courses-list .complete-sem-row-grade'));
    const grades = {};
    selects.forEach(sel => {
        const cid = sel.getAttribute('data-course-id');
        if (cid) grades[cid] = sel.value || 'A';
    });

    const btn = document.getElementById('btn-confirm-complete-sem');
    if (btn) btn.disabled = true;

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
            const data = await res.json().catch(() => ({}));
            if (!res.ok) { showAlert(data.error || 'Failed to complete semester.'); return null; }
            return data;
        })
        .then(data => {
            if (!data) return;
            closeCompleteSemesterModal();
            if (window.showToast) window.showToast(data.message || 'Semester completed!', 'success');
            setTimeout(() => window.location.reload(), 450);
        })
        .catch(() => showAlert('Network error while completing semester.'))
        .finally(() => { if (btn) btn.disabled = false; });
}

function renderPrerequisiteGraph(detail) {
    const host = document.getElementById('detail-prereq-graph');
    if (!host) return;
    const nodes = Array.isArray(detail.graphNodes) ? detail.graphNodes : [];
    const edges = Array.isArray(detail.graphEdges) ? detail.graphEdges : [];

    if (nodes.length <= 1 && edges.length === 0) {
        host.innerHTML = '<span class="detail-empty-chain">Standalone course — no prerequisite or downstream links.</span>';
        return;
    }

    const layersMap = new Map();
    nodes.forEach(n => {
        const l = Number(n.layer || 0);
        if (!layersMap.has(l)) layersMap.set(l, []);
        layersMap.get(l).push(n);
    });

    const sortedLayers = Array.from(layersMap.keys()).sort((a, b) => a - b);
    const colWidth = 148;
    const nodeW = 114;
    const nodeH = 44;
    const padX = 16;
    const padY = 18;
    const rowGap = 58;

    const maxRows = Math.max(...sortedLayers.map(l => layersMap.get(l).length), 1);
    const svgW = Math.max(360, sortedLayers.length * colWidth + padX * 2);
    const svgH = Math.max(100, maxRows * rowGap + padY * 2);

    const posByCode = new Map();
    sortedLayers.forEach((layerKey, colIdx) => {
        const group = layersMap.get(layerKey);
        const totalGroupH = group.length * nodeH + (group.length - 1) * 14;
        const startY = (svgH - totalGroupH) / 2;
        const x = padX + colIdx * colWidth;
        group.forEach((node, rowIdx) => {
            const y = startY + rowIdx * (nodeH + 14);
            posByCode.set(node.code, { x, y, node });
        });
    });

    const statusColors = {
        COMPLETED: { fill: 'var(--success-soft)', stroke: 'var(--success)', text: 'var(--success)' },
        ENROLLED: { fill: 'var(--brand-soft)', stroke: 'var(--brand)', text: 'var(--brand)' },
        IN_CART: { fill: 'var(--ai-soft)', stroke: 'var(--ai-text)', text: 'var(--ai-text)' },
        ELIGIBLE: { fill: 'var(--bg-surface)', stroke: 'var(--border-strong)', text: 'var(--text-primary)' },
        LOCKED: { fill: 'var(--danger-soft)', stroke: 'var(--danger)', text: 'var(--danger)' }
    };

    let svg = `<svg class="dag-svg" width="${svgW}" height="${svgH}" viewBox="0 0 ${svgW} ${svgH}" role="img" aria-label="Course prerequisite graph">
        <defs>
            <marker id="dag-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                <path d="M 0 1 L 10 5 L 0 9 z" fill="var(--text-muted)"/>
            </marker>
        </defs>`;

    edges.forEach(edge => {
        const from = posByCode.get(edge.fromCode);
        const to = posByCode.get(edge.toCode);
        if (!from || !to) return;
        const x1 = from.x + nodeW;
        const y1 = from.y + nodeH / 2;
        const x2 = to.x - 2;
        const y2 = to.y + nodeH / 2;
        const cx = (x1 + x2) / 2;
        svg += `<path d="M ${x1} ${y1} C ${cx} ${y1}, ${cx} ${y2}, ${x2} ${y2}" fill="none" stroke="var(--text-muted)" stroke-width="1.5" marker-end="url(#dag-arrow)" opacity="0.75"/>`;
    });

    posByCode.forEach(({ x, y, node }) => {
        const isCurrent = node.code === detail.code;
        const palette = statusColors[node.status] || statusColors.ELIGIBLE;
        const fill = isCurrent ? 'var(--brand)' : palette.fill;
        const stroke = isCurrent ? 'var(--brand)' : palette.stroke;
        const codeText = isCurrent ? 'var(--brand-contrast)' : palette.text;
        const subText = isCurrent ? 'var(--brand-contrast)' : 'var(--text-muted)';

        svg += `<g class="dag-node-group" data-node-course-id="${node.courseId}" tabindex="0">
            <title>${escapeHtml(node.code + ' — ' + node.name + ' (' + node.status + ')')}</title>
            <rect x="${x}" y="${y}" width="${nodeW}" height="${nodeH}" rx="8" fill="${fill}" stroke="${stroke}" stroke-width="${isCurrent ? 2 : 1.4}"/>
            <text x="${x + nodeW / 2}" y="${y + 18}" text-anchor="middle" fill="${codeText}" font-family="var(--font-mono)" font-size="11.5" font-weight="700">${escapeHtml(node.code)}</text>
            <text x="${x + nodeW / 2}" y="${y + 33}" text-anchor="middle" fill="${subText}" font-size="9.5">${node.credits} ECTS · ${escapeHtml(node.status)}</text>
        </g>`;
    });

    svg += '</svg>';
    host.innerHTML = svg;

    host.querySelectorAll('.dag-node-group').forEach(group => {
        group.addEventListener('click', () => {
            const cid = group.getAttribute('data-node-course-id');
            if (cid && String(cid) !== String(detail.id)) {
                openCourseDetailModal(cid);
            }
        });
    });
}

function closeCourseDetailModal() {
    const modal = document.getElementById('course-detail-modal');
    if (modal) modal.style.display = 'none';
}

document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
        closeCourseDetailModal();
    } else if (e.key === '/' && !['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement?.tagName)) {
        const search = document.getElementById('catalog-search');
        if (search) {
            e.preventDefault();
            toggleCatalogDrawer(true);
            search.focus();
        }
    }
});

const courseDetailBackdrop = document.getElementById('course-detail-modal');
if (courseDetailBackdrop) {
    courseDetailBackdrop.addEventListener('click', (e) => {
        if (e.target === courseDetailBackdrop) closeCourseDetailModal();
    });
}

function switchPlannerView(viewName) {
    const cartSection = document.getElementById('cart-panel-section');
    const roadmapSection = document.getElementById('roadmap-board-section');
    const graphSection = document.getElementById('curriculum-graph-section');
    const compareSection = document.getElementById('compare-drafts-section');

    const tabs = {
        cart: document.getElementById('tab-cart-view'),
        roadmap: document.getElementById('tab-roadmap-view'),
        graph: document.getElementById('tab-graph-view'),
        compare: document.getElementById('tab-compare-view')
    };

    const mode = tabs[viewName] ? viewName : 'cart';
    if (cartSection) cartSection.style.display = mode === 'cart' ? 'block' : 'none';
    if (roadmapSection) roadmapSection.style.display = mode === 'roadmap' ? 'block' : 'none';
    if (graphSection) graphSection.style.display = mode === 'graph' ? 'block' : 'none';
    if (compareSection) compareSection.style.display = mode === 'compare' ? 'block' : 'none';

    Object.entries(tabs).forEach(([key, el]) => {
        if (!el) return;
        const active = key === mode;
        el.classList.toggle('active', active);
        el.setAttribute('aria-selected', String(active));
    });
    if (typeof window.initSegmentedControls === 'function') {
        window.initSegmentedControls();
    }

    if (mode === 'graph') loadAndRenderFullCurriculumGraph();
    if (mode === 'compare') populateCompareDraftSelects();
}

let draggedRoadmapCourseId = null;
const roadmapUndoStack = [];

function updateUndoButtonState() {
    const btn = document.getElementById('btn-undo-roadmap');
    if (btn) btn.disabled = roadmapUndoStack.length === 0;
}

function handleRoadmapDragStart(event) {
    const card = event.currentTarget;
    if (card && card.getAttribute('data-status') === 'COMPLETED') {
        event.preventDefault();
        return;
    }
    draggedRoadmapCourseId = card ? card.getAttribute('data-course-id') : null;
    if (card) {
        card.classList.add('is-dragging');
        card.addEventListener('dragend', () => card.classList.remove('is-dragging'), { once: true });
    }
    if (event.dataTransfer && draggedRoadmapCourseId) {
        event.dataTransfer.setData('text/plain', draggedRoadmapCourseId);
        event.dataTransfer.effectAllowed = 'move';
    }
}

function handleRoadmapDragOver(event) {
    event.preventDefault();
    if (event.dataTransfer) event.dataTransfer.dropEffect = 'move';
    event.currentTarget.classList.add('drag-over');
}

function handleRoadmapDragLeave(event) {
    event.currentTarget.classList.remove('drag-over');
}

function handleRoadmapDrop(event) {
    event.preventDefault();
    const col = event.currentTarget;
    col.classList.remove('drag-over');
    const targetSemester = col.getAttribute('data-semester');
    const courseId = (event.dataTransfer && event.dataTransfer.getData('text/plain')) || draggedRoadmapCourseId;
    draggedRoadmapCourseId = null;
    if (courseId && targetSemester) {
        moveRoadmapCourse(courseId, targetSemester);
    }
}

function moveRoadmapCourse(courseId, targetSemester, isUndo) {
    hideAlert();
    const cardEl = document.getElementById('roadmap-card-' + courseId);
    const prevSemester = cardEl ? cardEl.getAttribute('data-semester') : null;

    fetch('/planner/roadmap/move?courseId=' + encodeURIComponent(courseId) + '&targetSemester=' + encodeURIComponent(targetSemester), {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to move course on roadmap.');
                return null;
            }
            return data;
        })
        .then(board => {
            if (board) {
                if (!isUndo && prevSemester && String(prevSemester) !== String(targetSemester)) {
                    roadmapUndoStack.push({ courseId: String(courseId), semester: String(prevSemester) });
                    updateUndoButtonState();
                }
                renderRoadmapBoard(board);
            }
        })
        .catch(() => showAlert('Unable to update roadmap placement.'));
}

function undoRoadmapMove() {
    if (roadmapUndoStack.length === 0) return;
    const prev = roadmapUndoStack.pop();
    updateUndoButtonState();
    moveRoadmapCourse(prev.courseId, prev.semester, true);
    if (window.showToast) window.showToast('Reverted previous roadmap move.', 'info');
}

function resetRoadmap() {
    const doReset = () => {
        hideAlert();
        fetch('/planner/roadmap/reset', {
            method: 'POST',
            headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
        })
            .then(async res => {
                if (res.status === 401) {
                    window.location.href = '/login';
                    return null;
                }
                const data = await res.json().catch(() => ({}));
                if (!res.ok) {
                    showAlert(data.error || 'Failed to reset roadmap.');
                    return null;
                }
                return data;
            })
            .then(board => {
                if (board) {
                    roadmapUndoStack.length = 0;
                    updateUndoButtonState();
                    renderRoadmapBoard(board);
                    if (window.showToast) window.showToast('Roadmap restored to default 8-semester plan.', 'success');
                }
            })
            .catch(() => showAlert('Unable to reset roadmap right now.'));
    };

    if (typeof window.confirmAction === 'function') {
        window.confirmAction({
            title: 'Reset 8-Semester Roadmap',
            message: 'Restore all 8 semesters to the default SDU curriculum? Completed and enrolled courses remain locked.',
            confirmLabel: 'Reset Roadmap',
            danger: true,
            onConfirm: doReset
        });
    } else {
        doReset();
    }
}

function removeRoadmapCourse(courseId) {
    hideAlert();
    fetch('/planner/roadmap/remove?courseId=' + encodeURIComponent(courseId), {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to remove course from roadmap.');
                return null;
            }
            return data;
        })
        .then(board => {
            if (board) renderRoadmapBoard(board);
        })
        .catch(() => showAlert('Unable to remove course from roadmap.'));
}

function applyRoadmapPacing() {
    hideAlert();
    const select = document.getElementById('pacing-strategy-select');
    const strategy = select ? select.value : 'BALANCED';
    const btn = document.getElementById('btn-apply-pacing');
    const originalLabel = btn ? btn.textContent : 'Rearrange Roadmap';
    if (btn) {
        btn.disabled = true;
        btn.textContent = 'Optimizing...';
    }
    fetch('/planner/roadmap/pacing?strategy=' + encodeURIComponent(strategy), {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to apply pacing strategy.');
                return null;
            }
            return data;
        })
        .then(board => {
            if (board) {
                renderRoadmapBoard(board);
                if (window.showToast) window.showToast('Roadmap updated for ' + strategy + ' pacing.', 'success');
            }
        })
        .catch(() => showAlert('Unable to rearrange roadmap right now.'))
        .finally(() => {
            if (btn) {
                btn.disabled = false;
                btn.textContent = originalLabel;
            }
        });
}

function renderSemesterColHtml(sem) {
    const cardsHtml = Array.isArray(sem.courses) && sem.courses.length > 0
        ? sem.courses.map(card => {
            const isCompleted = card.status === 'COMPLETED';
            const violationHtml = card.prerequisiteViolation
                ? `<div class="badge-roadmap-violation">Missing/out-of-order prereq: ${escapeHtml((card.violatedPrerequisites || []).join(', '))}</div>`
                : '';
            const seasonWarningHtml = card.seasonMismatch
                ? `<div class="badge-season-conflict">${escapeHtml(card.seasonWarning || 'Season mismatch')}</div>`
                : '';
            const seasonLabel = card.season === 'FALL' ? 'Fall Only' : (card.season === 'SPRING' ? 'Spring Only' : 'Fall/Spring');
            const moveControlsHtml = !isCompleted
                ? `<div class="roadmap-card-move-controls">
                       <select class="roadmap-move-select" aria-label="Move course to semester" data-course-id="${card.courseId}" onchange="moveRoadmapCourse(this.getAttribute('data-course-id'), this.value)">
                           ${[1, 2, 3, 4, 5, 6, 7, 8].map(s => `<option value="${s}" ${s === sem.semester ? 'selected' : ''}>Sem ${s}</option>`).join('')}
                       </select>
                       <button type="button" class="btn-roadmap-remove" title="Remove from roadmap" data-course-id="${card.courseId}" onclick="removeRoadmapCourse(this.getAttribute('data-course-id'))">×</button>
                   </div>`
                : '<span class="locked-label" title="Completed courses are locked">Locked</span>';
            const cardClasses = 'roadmap-course-card'
                + (card.prerequisiteViolation ? ' card-prereq-violation' : '')
                + (card.seasonMismatch ? ' card-season-mismatch' : '')
                + (isCompleted ? ' card-locked-completed' : '');
            return `
                <div class="${cardClasses}" id="roadmap-card-${card.courseId}" data-course-id="${card.courseId}" data-semester="${sem.semester}" data-season-mismatch="${Boolean(card.seasonMismatch)}" data-status="${escapeHtml(card.status)}" draggable="${!isCompleted}" ondragstart="handleRoadmapDragStart(event)">
                    <div class="roadmap-card-top">
                        <span class="course-code mono">${escapeHtml(card.code)}</span>
                        <span class="credit-tag tabular-nums">${card.credits} ECTS</span>
                    </div>
                    <div class="roadmap-card-name">${escapeHtml(card.name)}</div>
                    <div class="roadmap-card-badges">
                        <span class="badge-type">${escapeHtml(card.category || card.courseType)}</span>
                        <span class="badge-season">${seasonLabel}</span>
                        <span class="roadmap-status-badge status-${escapeHtml((card.status || 'planned').toLowerCase())}">${escapeHtml(card.status)}</span>
                        ${card.legacyTranscript ? '<span class="badge-legacy-transcript" title="Completed course from your imported transcript (outside the 2026 handbook)">Transcript</span>' : ''}
                    </div>
                    ${violationHtml}
                    ${seasonWarningHtml}
                    <div class="roadmap-card-actions">
                        <button type="button" class="btn-course-details" data-course-id="${card.courseId}" onclick="openCourseDetailModal(${card.courseId})">Details</button>
                        ${moveControlsHtml}
                    </div>
                </div>
            `;
        }).join('')
        : '<div class="roadmap-empty-slot">Drop a course here</div>';

    const stateClass = 'state-' + (sem.workloadState || 'light').toLowerCase();
    const overloadBadge = sem.overloaded ? '<span class="badge-overload-warning">Overload (&gt;30 ECTS)</span>' : '';
    return `
        <div class="roadmap-semester-col ${sem.overloaded ? 'semester-overloaded' : ''}" id="roadmap-semester-${sem.semester}" data-semester="${sem.semester}" data-season="${sem.season || 'FALL'}" ondragover="handleRoadmapDragOver(event)" ondragleave="handleRoadmapDragLeave(event)" ondrop="handleRoadmapDrop(event)">
            <div class="roadmap-semester-header">
                <div>
                    <h3 class="roadmap-sem-title">${escapeHtml(sem.title)}</h3>
                    <span class="roadmap-sem-load ${stateClass}">${escapeHtml(sem.workloadState)}</span>
                    ${overloadBadge}
                </div>
                <span class="roadmap-sem-credits tabular-nums">${sem.totalCredits} ECTS</span>
            </div>
            <div class="roadmap-semester-cards">${cardsHtml}</div>
        </div>
    `;
}

function renderRoadmapBoard(board) {
    if (!board || !Array.isArray(board.semesters)) return;
    const totalCreditsEl = document.getElementById('roadmap-total-credits');
    const totalCoursesEl = document.getElementById('roadmap-total-courses');
    if (totalCreditsEl) totalCreditsEl.textContent = board.totalCredits;
    if (totalCoursesEl) totalCoursesEl.textContent = board.totalCourses;

    const pacingSummaryEl = document.getElementById('roadmap-pacing-summary');
    if (pacingSummaryEl && board.pacingSummary) pacingSummaryEl.textContent = board.pacingSummary;
    const pacingSelect = document.getElementById('pacing-strategy-select');
    if (pacingSelect && board.activePacingStrategy) {
        const hasOption = Array.from(pacingSelect.options).some(opt => opt.value === board.activePacingStrategy);
        if (hasOption) {
            pacingSelect.value = board.activePacingStrategy;
        }
    }

    const prereqConflictEl = document.getElementById('roadmap-prereq-conflicts');
    if (prereqConflictEl) {
        const count = board.prerequisiteConflictCount || 0;
        prereqConflictEl.className = 'validation-pill ' + (count > 0 ? 'pill-danger' : 'pill-ok');
        prereqConflictEl.textContent = count > 0 ? (`${count} Prereq Conflict(s)`) : '✓ Prereqs Valid';
    }

    const overloadEl = document.getElementById('roadmap-overload-count');
    if (overloadEl) {
        const ov = board.overloadedSemesterCount || 0;
        overloadEl.className = 'validation-pill ' + (ov > 0 ? 'pill-warn' : 'pill-ok');
        overloadEl.textContent = ov > 0 ? (`${ov} Overloaded Semester(s)`) : '✓ Load ≤ 30 ECTS';
    }

    const seasonConflictEl = document.getElementById('roadmap-season-conflicts');
    if (seasonConflictEl) {
        const sc = board.seasonConflictCount || 0;
        seasonConflictEl.className = 'validation-pill ' + (sc > 0 ? 'pill-warn' : 'pill-ok');
        seasonConflictEl.textContent = sc > 0 ? (`${sc} Season Mismatch(es)`) : '✓ Seasons Compatible';
    }

    renderCurriculumDifferencesPanel(board.curriculumDifferences || []);

    const grid = document.getElementById('roadmap-grid');
    if (!grid) return;

    const yearTitles = [
        'Year 1 — Foundation',
        'Year 2 — Core Engineering',
        'Year 3 — Specialization',
        'Year 4 — Capstone & Industry'
    ];

    let html = '';
    for (let y = 0; y < 4; y++) {
        const fallSem = board.semesters[y * 2];
        const springSem = board.semesters[y * 2 + 1];
        html += `<div class="roadmap-year-group">
            <div class="roadmap-year-header"><span class="roadmap-year-title">${yearTitles[y]}</span></div>
            <div class="roadmap-year-cols">
                ${fallSem ? renderSemesterColHtml(fallSem) : ''}
                ${springSem ? renderSemesterColHtml(springSem) : ''}
            </div>
        </div>`;
    }
    grid.innerHTML = html;
}

function setDraftName(name) {
    const input = document.getElementById('draft-name-input');
    if (input) {
        input.value = name;
        input.focus();
    }
}

function savePlanDraft() {
    hideAlert();
    const input = document.getElementById('draft-name-input');
    const name = input ? input.value.trim() : '';
    if (!name) {
        showAlert('Please enter a draft name (e.g. Safe plan or Ambitious plan).');
        return;
    }

    const existingNames = Array.from(document.querySelectorAll('#saved-drafts-list .course-code'))
        .map(el => el.textContent.trim().toLowerCase());
    const performSave = () => {
        const pacingSelect = document.getElementById('pacing-strategy-select');
        const strategy = pacingSelect ? pacingSelect.value : 'BALANCED';

        fetch('/planner/drafts/save?name=' + encodeURIComponent(name) + '&pacingStrategy=' + encodeURIComponent(strategy), {
            method: 'POST',
            headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
        })
            .then(async res => {
                if (res.status === 401) {
                    window.location.href = '/login';
                    return null;
                }
                const data = await res.json().catch(() => ({}));
                if (!res.ok) {
                    showAlert(data.error || 'Failed to save plan draft.');
                    return null;
                }
                return data;
            })
            .then(data => {
                if (data && Array.isArray(data.drafts)) {
                    if (input) input.value = '';
                    renderPlanDrafts(data.drafts);
                    if (window.showToast) window.showToast('Plan draft saved.', 'success');
                }
            })
            .catch(() => showAlert('Unable to save plan draft.'));
    };

    if (existingNames.includes(name.toLowerCase()) && typeof window.confirmAction === 'function') {
        window.confirmAction({
            title: 'Overwrite Existing Draft',
            message: `A draft named "${name}" already exists. Overwrite it with your current cart & roadmap?`,
            confirmLabel: 'Overwrite',
            danger: false,
            onConfirm: performSave
        });
    } else {
        performSave();
    }
}

function loadPlanDraft(draftId) {
    hideAlert();
    fetch('/planner/drafts/' + encodeURIComponent(draftId) + '/load', {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(async res => {
            if (res.status === 401) {
                window.location.href = '/login';
                return null;
            }
            const data = await res.json().catch(() => ({}));
            if (!res.ok) {
                showAlert(data.error || 'Failed to load plan draft.');
                return null;
            }
            return data;
        })
        .then(data => {
            if (data) {
                if (data.cart) renderCart(data.cart);
                if (data.roadmap) renderRoadmapBoard(data.roadmap);
                if (window.showToast) window.showToast('Draft loaded into workspace.', 'success');
            }
        })
        .catch(() => showAlert('Unable to load plan draft.'));
}

function deletePlanDraft(draftId) {
    const performDelete = () => {
        hideAlert();
        fetch('/planner/drafts/' + encodeURIComponent(draftId) + '/delete', {
            method: 'POST',
            headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
        })
            .then(async res => {
                if (res.status === 401) {
                    window.location.href = '/login';
                    return null;
                }
                const data = await res.json().catch(() => ({}));
                if (!res.ok) {
                    showAlert(data.error || 'Failed to delete plan draft.');
                    return null;
                }
                return data;
            })
            .then(data => {
                if (data && Array.isArray(data.drafts)) {
                    renderPlanDrafts(data.drafts);
                    if (window.showToast) window.showToast('Plan draft deleted.', 'info');
                }
            })
            .catch(() => showAlert('Unable to delete plan draft.'));
    };

    if (typeof window.confirmAction === 'function') {
        window.confirmAction({
            title: 'Delete Plan Draft',
            message: 'Are you sure you want to permanently delete this saved plan draft?',
            confirmLabel: 'Delete',
            danger: true,
            onConfirm: performDelete
        });
    } else {
        performDelete();
    }
}

function renderPlanDrafts(drafts) {
    const emptyEl = document.getElementById('saved-drafts-empty');
    const listEl = document.getElementById('saved-drafts-list');
    if (!listEl || !emptyEl) return;

    if (!Array.isArray(drafts) || drafts.length === 0) {
        emptyEl.style.display = 'block';
        listEl.style.display = 'none';
        listEl.innerHTML = '';
        return;
    }
    emptyEl.style.display = 'none';
    listEl.style.display = 'flex';
    listEl.innerHTML = drafts.map(d => {
        const status = d.approvalStatus || 'DRAFT';
        const submitBtn = (status !== 'SUBMITTED' && status !== 'APPROVED')
            ? `<button type="button" class="btn-course-details btn-submit-draft" data-draft-id="${d.id}" onclick="submitPlanDraft(${d.id})">Submit</button>`
            : '';
        const commentLine = d.advisorComment
            ? `<span class="advisor-comment-line">Advisor note: ${escapeHtml(d.advisorComment)}</span>`
            : '';
        return `
        <li class="cart-item draft-item" id="draft-item-${d.id}">
            <div class="item-info">
                <div class="item-code-credits">
                    <span class="course-code">${escapeHtml(d.name)}</span>
                    <span class="credit-tag tabular-nums">${d.totalCredits} ECTS</span>
                    <span class="badge-type">${escapeHtml(d.pacingStrategy || 'BALANCED')}</span>
                    <span class="approval-pill status-${escapeHtml(status.toLowerCase())}">${escapeHtml(status)}</span>
                </div>
                <span class="course-name">${escapeHtml(d.cartCodesSummary || 'Saved plan')}</span>
                ${commentLine}
            </div>
            <div class="draft-item-actions">
                <button type="button" class="btn-course-details" data-draft-id="${d.id}" onclick="loadPlanDraft(${d.id})">Load</button>
                <button type="button" class="btn-course-details" data-draft-id="${d.id}" onclick="sharePlanDraft(${d.id})">Share</button>
                ${submitBtn}
                <button type="button" class="btn-cancel-enrolled" data-draft-id="${d.id}" onclick="deletePlanDraft(${d.id})">Delete</button>
            </div>
        </li>
        `;
    }).join('');
}

function updateCartEffortPill(items) {
    const pill = document.getElementById('cart-effort-pill');
    if (!pill) return;
    const list = Array.isArray(items) && items.length > 0
        ? items
        : Array.from(document.querySelectorAll('#cart-items-list .cart-item')).map(li => ({
            courseId: (li.id || '').replace('cart-item-', ''),
            credits: parseInt(li.querySelector('.credit-tag')?.textContent || '0', 10) || 0
        }));

    let hours = 0;
    list.forEach(item => {
        const catEl = document.querySelector(`.catalog-item[data-course-id="${item.courseId}"]`);
        const diff = catEl ? (parseInt(catEl.getAttribute('data-difficulty') || '3', 10) || 3) : 3;
        const cr = Number(item.credits || 0);
        hours += cr * (1.2 + diff * 0.35);
    });
    pill.textContent = '~' + Math.round(hours) + ' hrs/wk';
}

function sharePlanDraft(draftId) {
    fetch('/planner/drafts/' + encodeURIComponent(draftId) + '/share', {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(res => res.json().then(body => ({ ok: res.ok, body })))
        .then(({ ok, body }) => {
            if (!ok) {
                showAlert(body.error || 'Could not generate share link.');
                return;
            }
            const fullUrl = window.location.origin + body.shareUrl;
            if (Array.isArray(body.drafts)) renderPlanDrafts(body.drafts);
            if (navigator.clipboard && window.isSecureContext) {
                navigator.clipboard.writeText(fullUrl).catch(() => {});
            }
            if (window.showToast) window.showToast('Share link ready & copied: ' + body.shareUrl, 'success');
        })
        .catch(() => showAlert('Unable to generate shareable link.'));
}

function submitPlanDraft(draftId) {
    fetch('/planner/drafts/' + encodeURIComponent(draftId) + '/submit', {
        method: 'POST',
        headers: Object.assign({ 'Accept': 'application/json' }, window.advisorCsrfHeaders ? window.advisorCsrfHeaders() : {})
    })
        .then(res => res.json().then(body => ({ ok: res.ok, body })))
        .then(({ ok, body }) => {
            if (!ok) {
                showAlert(body.error || 'Could not submit draft for advisor review.');
                return;
            }
            if (Array.isArray(body.drafts)) renderPlanDrafts(body.drafts);
            if (window.showToast) window.showToast('Draft submitted for faculty advisor review!', 'success');
        })
        .catch(() => showAlert('Unable to submit draft for advisor review.'));
}

async function loadAndRenderFullCurriculumGraph() {
    const host = document.getElementById('full-curriculum-svg-host');
    const summaryEl = document.getElementById('critical-path-summary');
    if (!host) return;
    host.innerHTML = '<div class="skeleton-line" style="width:90%"></div>';

    try {
        const res = await fetch('/planner/curriculum-graph', { headers: { 'Accept': 'application/json' } });
        if (!res.ok) {
            host.innerHTML = '<span class="detail-empty-chain">Could not load degree dependency map.</span>';
            return;
        }
        const graph = await res.json();
        const nodes = Array.isArray(graph.nodes) ? graph.nodes : [];
        const edges = Array.isArray(graph.edges) ? graph.edges : [];
        const criticalCodes = Array.isArray(graph.criticalPathCodes) ? graph.criticalPathCodes : [];

        if (summaryEl) {
            summaryEl.innerHTML = criticalCodes.length > 0
                ? `<strong>Longest Critical Prerequisite Chain:</strong> ${criticalCodes.map(c => `<span class="mono">${escapeHtml(c)}</span>`).join(' → ')}`
                : 'Showing all curriculum courses across Semesters 1–8.';
        }

        const bySem = new Map();
        for (let s = 1; s <= 8; s++) bySem.set(s, []);
        nodes.forEach(n => {
            const sem = Math.max(1, Math.min(8, Number(n.semester || 1)));
            bySem.get(sem).push(n);
        });

        const colW = 144;
        const nodeW = 114;
        const nodeH = 44;
        const padX = 16;
        const padTop = 36;
        const rowGap = 56;
        const maxRows = Math.max(...Array.from(bySem.values()).map(arr => arr.length), 1);
        const svgW = 8 * colW + padX * 2;
        const svgH = padTop + maxRows * rowGap + 24;

        const pos = new Map();
        for (let s = 1; s <= 8; s++) {
            const list = bySem.get(s);
            const x = padX + (s - 1) * colW;
            list.forEach((node, idx) => {
                pos.set(node.code, { x, y: padTop + idx * rowGap, node });
            });
        }

        const colors = {
            COMPLETED: { fill: 'var(--success-soft)', stroke: 'var(--success)', text: 'var(--success)' },
            ENROLLED: { fill: 'var(--brand-soft)', stroke: 'var(--brand)', text: 'var(--brand)' },
            PLANNED: { fill: 'var(--bg-surface)', stroke: 'var(--border-strong)', text: 'var(--text-primary)' }
        };

        let svg = `<svg width="${svgW}" height="${svgH}" viewBox="0 0 ${svgW} ${svgH}" role="img" aria-label="Full 8-semester dependency graph">
            <defs>
                <marker id="full-dag-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
                    <path d="M 0 1 L 10 5 L 0 9 z" fill="var(--text-muted)"/>
                </marker>
            </defs>`;

        for (let s = 1; s <= 8; s++) {
            const x = padX + (s - 1) * colW + nodeW / 2;
            svg += `<text x="${x}" y="20" text-anchor="middle" fill="var(--text-muted)" font-size="11" font-weight="700">Sem ${s}</text>`;
        }

        edges.forEach(e => {
            const f = pos.get(e.fromCode);
            const t = pos.get(e.toCode);
            if (!f || !t) return;
            const isCritical = f.node.criticalPath && t.node.criticalPath;
            const x1 = f.x + nodeW;
            const y1 = f.y + nodeH / 2;
            const x2 = t.x - 2;
            const y2 = t.y + nodeH / 2;
            const cx = (x1 + x2) / 2;
            svg += `<path d="M ${x1} ${y1} C ${cx} ${y1}, ${cx} ${y2}, ${x2} ${y2}" fill="none" stroke="${isCritical ? 'var(--gold)' : 'var(--text-muted)'}" stroke-width="${isCritical ? 2.4 : 1.3}" opacity="${isCritical ? 0.95 : 0.45}" marker-end="url(#full-dag-arrow)"/>`;
        });

        pos.forEach(({ x, y, node }) => {
            const pal = colors[node.status] || colors.PLANNED;
            const stroke = node.criticalPath ? 'var(--gold)' : pal.stroke;
            const strokeW = node.criticalPath ? 2.2 : 1.3;
            svg += `<g class="dag-node-group" data-node-course-id="${node.courseId}">
                <title>${escapeHtml(node.code + ' — ' + node.name + ' (Unlocks ' + node.unlockCount + ')')}</title>
                <rect x="${x}" y="${y}" width="${nodeW}" height="${nodeH}" rx="8" fill="${pal.fill}" stroke="${stroke}" stroke-width="${strokeW}"/>
                <text x="${x + nodeW / 2}" y="${y + 18}" text-anchor="middle" fill="${pal.text}" font-family="var(--font-mono)" font-size="11" font-weight="700">${escapeHtml(node.code)}</text>
                <text x="${x + nodeW / 2}" y="${y + 33}" text-anchor="middle" fill="var(--text-muted)" font-size="9">${node.credits} ECTS · unlocks ${node.unlockCount}</text>
            </g>`;
        });

        svg += '</svg>';
        host.innerHTML = svg;
        host.querySelectorAll('.dag-node-group').forEach(g => {
            g.addEventListener('click', () => openCourseDetailModal(g.getAttribute('data-node-course-id')));
        });
    } catch (err) {
        host.innerHTML = '<span class="detail-empty-chain">Failed to load degree dependency graph.</span>';
    }
}

async function populateCompareDraftSelects() {
    const leftSel = document.getElementById('compare-left-select');
    const rightSel = document.getElementById('compare-right-select');
    if (!leftSel || !rightSel) return;

    try {
        const res = await fetch('/planner/drafts', { headers: { 'Accept': 'application/json' } });
        if (!res.ok) return;
        const drafts = await res.json();
        const opts = (drafts || []).map(d => `<option value="${d.id}">${escapeHtml(d.name)} (${d.totalCredits} ECTS)</option>`).join('');
        leftSel.innerHTML = opts;
        rightSel.innerHTML = opts;
        if (drafts.length >= 2) {
            leftSel.selectedIndex = 0;
            rightSel.selectedIndex = 1;
            runDraftComparison();
        }
    } catch (e) {}
}

async function runDraftComparison() {
    const leftId = document.getElementById('compare-left-select')?.value;
    const rightId = document.getElementById('compare-right-select')?.value;
    const host = document.getElementById('plan-diff-result');
    if (!host) return;
    if (!leftId || !rightId) {
        host.innerHTML = '<div class="cart-placeholder">Save two drafts first to compare them side-by-side.</div>';
        return;
    }

    try {
        const res = await fetch(`/planner/drafts/compare?leftId=${encodeURIComponent(leftId)}&rightId=${encodeURIComponent(rightId)}`,
            { headers: { 'Accept': 'application/json' } });
        const diff = await res.json();
        if (!res.ok) {
            host.innerHTML = `<div class="cart-placeholder">${escapeHtml(diff.error || 'Comparison failed.')}</div>`;
            return;
        }
        const renderSide = (s) => `
            <div class="diff-side-card">
                <strong>${escapeHtml(s.name)}</strong>
                <div class="diff-metrics-row">
                    <span>${escapeHtml(s.pacingStrategy || 'BALANCED')}</span>
                    <span>· Cart ${s.cartCredits} ECTS</span>
                    <span>· ~${Math.round(s.estimatedWeeklyHours)} hrs/wk</span>
                    <span>· Diff ${s.avgDifficulty}/5</span>
                    <span>· Year 4: ${s.year4Credits} ECTS</span>
                </div>
                <div class="mono">${escapeHtml((s.cartCodes || []).join(', ') || 'No cart courses')}</div>
            </div>`;
        host.innerHTML = `
            <div class="diff-recommendation">${escapeHtml(diff.recommendation)}</div>
            <div class="diff-sides-grid">
                ${renderSide(diff.left)}
                ${renderSide(diff.right)}
            </div>
            <div class="diff-badges-row">
                <div><strong>Shared Courses:</strong> <span class="mono">${escapeHtml((diff.sharedCodes || []).join(', ') || 'None')}</span></div>
                <div><strong>Only in ${escapeHtml(diff.left.name)}:</strong> <span class="mono">${escapeHtml((diff.onlyInLeft || []).join(', ') || 'None')}</span></div>
                <div><strong>Only in ${escapeHtml(diff.right.name)}:</strong> <span class="mono">${escapeHtml((diff.onlyInRight || []).join(', ') || 'None')}</span></div>
            </div>`;
    } catch (e) {
        host.innerHTML = '<div class="cart-placeholder">Network error while comparing drafts.</div>';
    }
}

document.addEventListener('keydown', (e) => {
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'z') {
        const roadmapSection = document.getElementById('roadmap-board-section');
        if (roadmapSection && roadmapSection.style.display !== 'none' && roadmapUndoStack.length > 0) {
            e.preventDefault();
            undoRoadmapMove();
        }
    }
});

window.getPageCopilotContext = function getPageCopilotContext() {
    const parts = [];
    const modal = document.getElementById('course-detail-modal');
    if (modal && modal.style.display !== 'none' && lastInspectedCourseDetail) {
        const d = lastInspectedCourseDetail;
        parts.push(`Inspected Course Detail: ${d.code} — ${d.name} (${d.credits} ECTS, ${d.category}, difficulty ${d.difficulty}/5, season ${d.season}, prereqs: ${(d.prerequisiteCodes || []).join(', ') || 'None'}).`);
    }
    const roadmapSection = document.getElementById('roadmap-board-section');
    const viewName = (roadmapSection && roadmapSection.style.display !== 'none') ? '8-Semester Roadmap' : 'Semester Cart';
    parts.push(`Active Planner Tab: ${viewName}.`);
    return parts.join(' ');
};

function initDeepLinkCourseModal() {
    const params = new URLSearchParams(window.location.search);
    const courseId = params.get('course');
    const courseCode = params.get('courseCode');
    if (courseId) {
        openCourseDetailModal(courseId);
    } else if (courseCode) {
        const el = document.querySelector(`.catalog-item[data-course-code="${courseCode.toUpperCase()}"]`);
        if (el) openCourseDetailModal(el.getAttribute('data-course-id'));
    }
}

window.applyExternalRoadmapBoard = function applyExternalRoadmapBoard(board) {
    renderRoadmapBoard(board);
};

function renderCurriculumDifferencesPanel(diffs) {
    const panel = document.getElementById('roadmap-curriculum-diffs');
    const countEl = document.getElementById('roadmap-diffs-count');
    const listEl = document.getElementById('roadmap-diffs-list');
    if (!panel || !listEl) return;

    if (!Array.isArray(diffs) || diffs.length === 0) {
        panel.style.display = 'none';
        panel.removeAttribute('open');
        listEl.innerHTML = '';
        if (countEl) countEl.textContent = '0';
        return;
    }

    panel.style.display = '';
    if (countEl) countEl.textContent = String(diffs.length);
    listEl.innerHTML = diffs.map(diff => {
        const seasonLabel = diff.season === 'FALL' ? 'Fall Only' : (diff.season === 'SPRING' ? 'Spring Only' : 'Fall/Spring');
        return `
            <div class="roadmap-diff-item">
                <div class="roadmap-diff-info">
                    <span class="course-code mono">${escapeHtml(diff.code)}</span>
                    <span class="roadmap-diff-name">${escapeHtml(diff.name)}</span>
                    <span class="credit-tag tabular-nums">${diff.credits} ECTS</span>
                    <span class="badge-season">${seasonLabel}</span>
                    <span class="roadmap-diff-rec">Handbook Sem ${diff.recommendedSemester}</span>
                </div>
                <button type="button"
                        class="btn-course-details"
                        data-course-id="${diff.courseId}"
                        data-target-sem="${diff.suggestedFutureSemester}"
                        onclick="moveRoadmapCourse(this.getAttribute('data-course-id'), this.getAttribute('data-target-sem'))">+ Plan in Sem ${diff.suggestedFutureSemester}</button>
            </div>
        `;
    }).join('');
}

if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', () => {
        filterCatalog();
        initDeepLinkCourseModal();
        updateCartEffortPill();
    });
} else {
    filterCatalog();
    initDeepLinkCourseModal();
    updateCartEffortPill();
}
