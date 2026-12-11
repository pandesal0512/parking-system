/*
 * Api: the one place that talks to the backend.
 * Every page uses this, so token handling and error handling live here only.
 *
 * The token is kept in sessionStorage: it is forgotten when the browser tab closes,
 * which is the safer choice on shared school computers.
 */
(function () {
    'use strict';

    const TOKEN_KEY = 'parking.token';

    class ApiError extends Error {
        constructor(status, code, message, fieldErrors) {
            super(message);
            this.status = status;
            this.code = code;
            this.fieldErrors = fieldErrors || {};
        }
    }

    function getToken() {
        try { return sessionStorage.getItem(TOKEN_KEY); } catch (e) { return null; }
    }

    function setToken(token) {
        try { sessionStorage.setItem(TOKEN_KEY, token); } catch (e) { /* storage blocked */ }
    }

    function clearToken() {
        try { sessionStorage.removeItem(TOKEN_KEY); } catch (e) { /* storage blocked */ }
    }

    async function request(method, path, body) {
        const headers = {};
        // A FormData (a file upload) sets its own Content-Type, with the boundary the server needs.
        const isForm = typeof FormData !== 'undefined' && body instanceof FormData;
        if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json';
        const token = getToken();
        if (token) headers['Authorization'] = 'Bearer ' + token;

        let response;
        try {
            response = await fetch(path, {
                method,
                headers,
                body: body !== undefined ? (isForm ? body : JSON.stringify(body)) : undefined
            });
        } catch (e) {
            throw new ApiError(0, 'NETWORK', 'Cannot reach the server. Check that the backend is running.');
        }

        let data = null;
        const text = await response.text();
        if (text) {
            try { data = JSON.parse(text); } catch (e) { /* not JSON */ }
        }

        if (!response.ok) {
            // A token that is expired or no longer valid: go back to the login page.
            if (response.status === 401 && token && data && data.code === 'UNAUTHORIZED') {
                clearToken();
                window.location.replace('index.html?expired=1');
            }
            throw new ApiError(
                response.status,
                data && data.code,
                (data && data.message) || 'The request failed (' + response.status + ').',
                data && data.fieldErrors
            );
        }
        return data;
    }

    /**
     * Downloads a file the server makes (for example a CSV). A plain link can't be used because
     * the token must travel in a header, so we fetch it and hand the browser the bytes.
     */
    async function download(path, fallbackName) {
        const token = getToken();
        let response;
        try {
            response = await fetch(path, { headers: token ? { Authorization: 'Bearer ' + token } : {} });
        } catch (e) {
            throw new ApiError(0, 'NETWORK', 'Cannot reach the server. Check that the backend is running.');
        }
        if (!response.ok) {
            let data = null;
            try { data = JSON.parse(await response.text()); } catch (e) { /* not JSON */ }
            throw new ApiError(response.status, data && data.code,
                (data && data.message) || 'The download failed (' + response.status + ').', data && data.fieldErrors);
        }
        let name = fallbackName;
        const disposition = response.headers.get('Content-Disposition') || '';
        const match = /filename="?([^";]+)"?/.exec(disposition);
        if (match) name = match[1];

        const url = URL.createObjectURL(await response.blob());
        const link = document.createElement('a');
        link.href = url;
        link.download = name;
        document.body.appendChild(link);
        link.click();
        link.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
    }

    /** Fetches an image the server only gives to signed-in staff and returns an address the page can show. */
    async function imageUrl(path) {
        const token = getToken();
        let response;
        try {
            response = await fetch(path, { headers: token ? { Authorization: 'Bearer ' + token } : {} });
        } catch (e) {
            throw new ApiError(0, 'NETWORK', 'Cannot reach the server. Check that the backend is running.');
        }
        if (!response.ok) {
            throw new ApiError(response.status, 'PHOTO_NOT_FOUND', response.status === 404
                ? 'This photo is no longer stored (old photos are deleted automatically).' : 'The photo could not be loaded.');
        }
        return URL.createObjectURL(await response.blob());
    }

    window.Api = {
        download,
        imageUrl,
        ApiError,
        getToken,
        setToken,
        clearToken,
        upload: (path, formData) => request('POST', path, formData),
        putForm: (path, formData) => request('PUT', path, formData),
        get: (path) => request('GET', path),
        post: (path, body) => request('POST', path, body === undefined ? {} : body),
        put: (path, body) => request('PUT', path, body),
        del: (path) => request('DELETE', path)
    };
})();
