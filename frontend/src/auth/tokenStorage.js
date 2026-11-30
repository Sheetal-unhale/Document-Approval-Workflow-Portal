/**
 * Centralized authentication token storage & security documentation.
 *
 * Security Architecture & Trade-offs:
 * 1. Primary Transport (HttpOnly Cookie):
 *    The backend sets an `HttpOnly; SameSite=Lax; Path=/` cookie (`approval_token`) on
 *    `/api/auth/login` and `/api/auth/register`, and expires it (`Max-Age=0`) on `/api/auth/logout`.
 *    With `withCredentials: true` on our Axios instance, the browser automatically attaches
 *    this cookie without exposing it to JavaScript (`document.cookie`).
 *
 * 2. Centralized Bearer Header Fallback (In-Memory + Tab-Scoped sessionStorage):
 *    For local cross-port development or environments where third-party/cross-port cookie rules
 *    require an `Authorization: Bearer <token>` header, the access token is held in memory and
 *    mirrored to tab-scoped `sessionStorage` (NOT persistent `localStorage`) through this single
 *    module.
 *    - Trade-off: Any token accessible to JS can be read if an XSS vulnerability exists. Using
 *      React's default escaping, avoiding `dangerouslySetInnerHTML`, preferring `HttpOnly` cookies,
 *      scoping fallback storage to `sessionStorage` (cleared when the tab closes), and revoking
 *      tokens server-side on `/api/auth/logout` mitigates this risk.
 */

const TOKEN_STORAGE_KEY = 'approval_portal_access_token';

let inMemoryToken = null;

export function getAccessToken() {
  if (inMemoryToken) {
    return inMemoryToken;
  }
  try {
    return window.sessionStorage.getItem(TOKEN_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function setAccessToken(token) {
  inMemoryToken = token || null;
  try {
    if (token) {
      window.sessionStorage.setItem(TOKEN_STORAGE_KEY, token);
    } else {
      window.sessionStorage.removeItem(TOKEN_STORAGE_KEY);
    }
  } catch {
    // Ignore storage quota / privacy mode errors; in-memory token remains active
  }
}

export function clearAccessToken() {
  inMemoryToken = null;
  try {
    window.sessionStorage.removeItem(TOKEN_STORAGE_KEY);
  } catch {
    // Ignore storage errors
  }
}
