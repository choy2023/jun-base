# 0006 — CSRF protection via double-submit cookie for the SPA

**Status:** Accepted · **Date:** 2026-12-05

## Context
Auth is a session cookie (ADR-0001), so the browser attaches credentials automatically on every request — including cross-site form posts. That is the textbook CSRF condition. The frontend is a hand-written SPA (no server-rendered forms), so the usual "hidden `_csrf` input" pattern does not apply.

## Options
1. **Disable CSRF, validate `Origin`/`Referer` in a filter** (Nice Chicken's `CsrfOriginFilter`). Simple, but relies on headers a few privacy browsers strip.
2. **Spring's `CookieCsrfTokenRepository.withHttpOnlyFalse()`** — server sets a readable `XSRF-TOKEN` cookie; the SPA copies it into `X-XSRF-TOKEN` on every mutating request; Spring compares. Standard double-submit pattern.
3. **Synchronizer token in the session** + a REST endpoint to fetch it. One more round-trip and more client state.

## Decision
Option 2, with `CsrfTokenRequestAttributeHandler` (plain, not `XorCsrfTokenRequestAttributeHandler`).

## The two traps worth remembering
1. Spring Security 6 defaults to the **XOR** request handler, which *rejects* a raw cookie value presented as a header — it expects the token the server rendered into the page. For a pure SPA that only has the cookie, the plain handler is required. The symptom is a 403 on every POST/PUT even though the cookie and header match.
2. `CsrfToken` is **deferred**: the `XSRF-TOKEN` cookie is only written when something actually reads the token. A server-rendered page reads it in the template; an SPA never does, so the first PUT gets a 403 with no cookie to echo. Fix: subclass `CsrfTokenRequestAttributeHandler`, and after `super.handle(...)` read `request.getAttribute(CsrfToken.class.getName())` and call `getToken()` on it. **Do not call the `Supplier` passed to `handle()` directly** — that mints a *new* token on every call, so every response carries a different cookie and the client can never match. Reading the attribute resolves the one token Spring already created for this request.

## Consequences
- **+** No server-side token state; works across restarts.
- **+** `/api/auth/login` is exempt (no session yet); everything else under `/api/**` requires the header.
- **−** Any XSS on the origin can read the cookie anyway — same as any double-submit scheme. The frontend loads no third-party scripts, which is the actual mitigation.
