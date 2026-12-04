/* Shared frontend helpers for SDU Academic Advisor */
(function () {
    'use strict';

    window.advisorCsrfHeaders = function advisorCsrfHeaders(extraHeaders) {
        const headers = Object.assign({}, extraHeaders || {});
        const tokenMeta = document.querySelector('meta[name="_csrf"]');
        const headerMeta = document.querySelector('meta[name="_csrf_header"]');
        if (tokenMeta && headerMeta) {
            const token = tokenMeta.getAttribute('content');
            const headerName = headerMeta.getAttribute('content');
            if (token && headerName) {
                headers[headerName] = token;
            }
        }
        return headers;
    };

    window.escapeHtml = function escapeHtml(str) {
        if (str === null || str === undefined) return '';
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#039;');
    };
})();
