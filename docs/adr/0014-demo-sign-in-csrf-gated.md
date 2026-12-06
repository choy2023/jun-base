# 0014: Demo sign-in is a CSRF-gated button, not a weak password

**Status:** Accepted · **Date:** 2026-12-06

## Context
The user asked for the manager password to be `0000` so that anyone visiting the portfolio could try editing. The intent is right (a visitor should feel the tool in ten seconds); the mechanism is wrong: `0000` is guessed by every scanner in under a second, and a README that says "password 0000" means the login is decoration. "Anyone can edit" also means a stranger can wipe the demo roster at 3am.

## Decision
- **`POST /api/auth/demo`** establishes the same manager session as a password login, marked with a session attribute (`AuthController.DEMO_ATTR`) so a later "demo sessions can read but not delete" rule has a hook.
- **It is not CSRF-exempt.** `/api/auth/login` is exempt because it has no session to protect; `/demo` *grants* one, so it costs a CSRF round-trip like any other state-changing POST. A bot hitting it cold (no cookies) gets 403, not a session. The SPA already holds the XSRF cookie from `/me`.
- **Off by default.** `base.demo-login=false` → the route returns 404 (not 403: its existence is not advertised) and `/me` reports `demoLogin:false`, so the SPA does not render the button. Flipping it off revokes the open door with one env var.
- **The password stays secret.** It is in `.env` as a bcrypt hash; nothing about it is in the repo.
- Read access was already public (ADR-0012); this adds *edit* access for anyone willing to click, while keeping the API surface authenticated.

## Consequences
- **+** A CV reader can edit in one click; a scanner still gets 401/403.
- **+** "Why a login if there is a demo button?" has a clean answer: the button *is* the login, through the front door.
- **−** While on, the demo roster can be wiped by anyone. Accepted for a portfolio instance; the data is a demo and `auto` rebuilds a week.
- **−** Demo sessions are indistinguishable from manager sessions for permissions today. `DEMO_ATTR` exists so that can change without a migration.
