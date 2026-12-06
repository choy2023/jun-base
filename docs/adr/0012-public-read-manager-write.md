# 0012 — Viewing is public; writing is manager-only

**Status:** Accepted · **Date:** 2026-12-06

## Context
V1 gated everything behind a password: an anonymous visitor to `/base/shift/` saw a login form and nothing else. The user's requirement was explicit: *everyone must be able to view; only editing needs a login.* The tool is also a portfolio piece — a visitor who cannot see the roster cannot evaluate it.

Is the data sensitive? The shop week contains staff first names, roles and shift times. The user has judged that acceptable to publish. If that changes, the rule is a one-line reversal.

## Decision
- **`GET /api/shift/**` is `permitAll`.** Staff, templates, the week, day notes and the ICS feed are readable without a session. (ICS with `staffId` is still filtered by query parameter, not by identity — it is public data either way.)
- **Every write stays `hasRole("MANAGER")`.** `PUT /POST /DELETE` on `/api/**` are unchanged, as are `/api/auth/*`.
- **The SPA no longer has a login screen.** It always renders the app. Without a session `body.readonly` is set: `.edit-only` elements (add/remove buttons, forms, auto-fill, clear, the inline role `<select>`, day-note dialog) are hidden, drag is disabled. A banner explains the mode and carries an inline password field. This is UX, **not** the security boundary — the server is.
- `/api/auth/me` remains permitAll and still runs through `CsrfFilter`, which is how the SPA obtains its XSRF cookie before the first write. Nothing about CSRF changes.

## Consequences
- **+** A CV reader can open the live tool and see a real roster in three seconds.
- **+** The login form is a five-line inline field instead of a wall.
- **−** Names and roles in the roster are public. Accepted by the user; reversible in one line.
- **−** Hiding controls is cosmetic — someone can still `curl` a PUT; it will 401. The e2e asserts both halves.
