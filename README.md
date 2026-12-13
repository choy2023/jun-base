# jun-base

The stateful cousin of [jun-hub](https://github.com/choy2023/jun-hub). jun-hub is static tools that finish in the browser with no build step and no server; **jun-base is the same idea for tools that need a server and a database**, one small Spring Boot app, one PostgreSQL, one deploy.

**Live:** [junhub.dev/base](https://junhub.dev/base), a small landing page listing the tools; the first one is the [Shift Planner](https://junhub.dev/base/shift/), **open to view, no login**; editing needs the manager password, or the one-click **Demo sign-in** button when `BASE_DEMO_LOGIN=true` (ADR-0012, ADR-0014). The landing mirrors jun-hub's shell (header, one-line hero, card grid, footer; `static/landing.js`), so a new tool is one entry there plus a folder, and each card shows this week's roster in one line through the public read API.

## Tools

| Tool | What | Status |
|---|---|---|
| **[shift-planner](https://junhub.dev/base/shift/)** | Weekly roster builder: staff availability, recurring shift templates, constraint-based auto-fill, rule validation, ICS export | beta |

Each tool lives in its own package (`dev.junhub.base.<tool>`) and owns its tables. Tools never import each other; shared code goes in `common/`. See [ADR-0007](docs/adr/0007-modular-monolith-one-table-set-per-tool.md).

## Stack

Java 21 · Spring Boot 4.0 · Spring Security 7 (session cookie + CSRF) · Spring Data JPA (Hibernate, `validate` only) · **Flyway** (schema as reviewed SQL) · PostgreSQL 15 · vanilla ES modules on the frontend (no framework, no build) · Docker Compose.

## shift-planner

### How it works
1. **Staff**, name, **role** (trial / junior / senior / manager, a closed list, never free text), max/min hours per week, availability as seven day toggles (Monday-first).
2. **Templates**, "Tuesday 09:00-17:00, need 2". Recurring weekly. A template whose end is **not after** its start crosses midnight: "22:00-02:00" is one 4-hour shift that starts on that weekday and finishes the next day (ADR-0009).
3. **Week**, a staff × day grid. Drag a person onto a day, click `+`, or hit **Auto-fill**.
4. **Auto-fill** keeps anything you pinned 📌 and fills the rest with a greedy most-constrained-first pass: it picks the slot with the fewest eligible people first, then gives each slot to the eligible person with the fewest hours so far (ties break toward people under their minimum). Unfillable slots are reported, not hidden.
5. **Rules** are re-evaluated on every change: availability, one-shift-per-day, max hours (error), min hours (warning), under/over-staffing per template, **senior cover**, every staffed shift needs at least one senior or manager on it (error; ADR-0010), and **minimum rest**, less than 10h between the end of one shift and the start of the next for the same person is an error, less than 12h a warning (ADR-0009; constants in `RuleValidator`). The auto-fill treats both errors as hard constraints: the first slot of every template goes to a senior (or the slot is reported unfilled, never filled with juniors), and it will leave a slot empty rather than schedule a close-until-02:00 followed by an open-at-10:20.
6. **ICS** exports the week (or one person's week) as a calendar file with stable UIDs, so re-importing an updated rota replaces events instead of duplicating them.
7. **Day notes**, click a date in the grid header (ADR-0011). **Closed** = no shifts that date, whatever the templates say: the template drops out of that week's required slots, the auto-fill cannot place anyone there, the column is hatched, and any assignments already on that day are removed (the API reports how many). **Note** = open as usual with a line of text shown on the grid and in the ICS `DESCRIPTION`. Notes are stored per date, not per week, so they sit alongside the accumulated weeks like a calendar (a holiday repeats only when you add next year's date, there is no yearly recurrence yet).
8. **Shift labels** pick from a preset list (opening / middle / close / late / open / weekend) or a custom word. The preset is stored as an English key, shown in the reader's language, and colours the chip (ADR-0015).
9. **Fixed crews**: a staff member can be limited to certain labels (opening only, late only). Auto-fill never crosses it; nothing selected means any shift (ADR-0016).
10. **Month view**, the Week / Month toggle (ADR-0013) lays the accumulated weeks out as a calendar: every shift as a chip on its date, closed days hatched, and hours + shift counts per staff member for the month. Read-only; the week view remains where rules are evaluated and edits happen.

### The scheduler in one paragraph
It is a pure function (`Scheduler.schedule(weekStart, templates, staff, existingPinned, random)`) with no Spring and no DB, so its 10 unit tests *are* the specification: fairness spread, most-constrained-first avoiding the classic greedy trap, pinned rows surviving and constraining the rest, determinism per seed. Why not a solver? Read [ADR-0004](docs/adr/0004-greedy-scheduler-over-solver.md).

## Architecture decisions

Short ADRs under [`docs/adr/`](docs/adr/README.md): single-password session auth, public read / manager write, ISO-Monday weeks, day notes, weekday-only availability, greedy over solver, Flyway over `ddl-auto`, CSRF double-submit for an SPA, modular monolith.

Two of them exist because I hit the wall and wrote it down so you don't have to:
- **CSRF + SPA**, the Xor handler rejects your cookie-as-header, and `CookieCsrfTokenRepository` is deferred so an over-eager ignore list means no cookie is ever issued.
- **Lombok + a broken import**, one bad `import` in any file makes javac fail before annotation processing, so every `@Getter` in the project "disappears" and you get 200 misleading `cannot find symbol: getId()` errors. Fix the real compile error first.

## Run it

```bash
cp .env.example .env          # fill DB creds + BASE_PASSWORD_HASH (bcrypt)
docker compose up -d --build  # api on 127.0.0.1:8083, db on 127.0.0.1:5434
```

Both ports bind to loopback only. In production the host's `jun-hub` nginx container proxies `/base/` to `base-api:8080` over a shared Docker network (`jun-edge`), and a cloudflared tunnel publishes it at `junhub.dev/base`. Nothing listens on the LAN.

Generate a bcrypt hash for `BASE_PASSWORD_HASH`:

```bash
./gradlew -q hashPassword -Ppassword='yours'
```

## Tests

```bash
./gradlew test     # 53 unit tests: scheduler spec (10), rule validator (7), id-keyed upserts (1),
                   # overnight + minimum rest (9), roles + senior cover (11), closed days (5), month grid (4), shift types (5). H2, no Docker needed.
```

The API itself is exercised by an end-to-end script (`scripts/api-test.js`, Node, no dependencies; 98 checks) against the running container: public read / 401 on anonymous write, auth, CSRF rejection, validation, roles, auto-schedule incl. senior cover and rest, closed days, month view, ICS shape. It owns its fixtures and clears them, so it is safe to re-run.

## Layout

```
src/main/java/dev/junhub/base/
├── auth/       login/logout/me, one principal, session cookie
├── config/     SecurityConfig (CSRF, CORS, session)
├── shift/      the tool: entities, repos, service, controller,
│               RuleValidator (pure), Scheduler (pure), IcsBuilder
└── BaseApplication.java
src/main/resources/
├── db/migration/V1__shift_planner.sql   ← schema lives here, reviewed
└── static/                              ← the SPA: index.html, i18n.js, shift/app.js, lang/
docs/adr/                                ← decisions and their consequences
```

## Relationship to jun-hub

| | jun-hub | jun-base |
|---|---|---|
| Tools | one-shot file transforms | stateful planning tools |
| Server | nginx static | Spring Boot + PostgreSQL |
| Build | none | Gradle (backend only; frontend is still no-build) |
| Data | never leaves the browser | stored in your own PostgreSQL, loopback-bound |
| Frontend | React (UMD) + htm | vanilla ES modules |
| i18n | same tiny `i18n.js`, same `lang/*.json`, shared `jun-lang` preference | ← |

## License

Personal project. Not a product.
