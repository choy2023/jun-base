# 0001 — Single-password + session-cookie auth

**Status:** Accepted · **Date:** 2026-12-05

## Context
jun-base hosts small internal tools for one household/business. The first user is the manager who builds rosters. There is no sign-up, no roles beyond "manager", and no self-service.

## Options
1. **Google OAuth2 + JWT in an HttpOnly cookie** (what Nice Chicken does). Industry-standard, but needs a user table, token refresh, a client id/secret, and a whole security filter chain for one principal.
2. **Basic auth per request.** Simple, but the browser shows its own ugly dialog and there is no logout.
3. **One shared password → server-side session cookie.** The bcrypt hash lives in an env var. The browser holds an opaque `JSESSIONID`; the server holds the Authentication in the session.

## Decision
Option 3.

## Consequences
- **+** No user table, no token format, no refresh logic. The entire auth surface is ~80 lines.
- **+** Session ids rotate on login (`request.changeSessionId()` is replaced by invalidate+create, equivalent), so session fixation is covered.
- **+** Sessions expire server-side (`maxInactiveInterval`, default 30 days) — revocable without the user's cooperation.
- **−** The password is shared, so there is no per-user audit. Acceptable: there is one user.
- **−** Server restarts invalidate sessions (in-memory sessions). Acceptable at this scale; switch to Spring Session + JDBC if it ever matters.
- If a second user appears, promote this to a `users` table and keep the session mechanism — the switch is additive, not a rewrite.
