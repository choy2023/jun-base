# Architecture Decision Records

Short, immutable log of the decisions that shaped jun-base. Newer ADRs may supersede older ones; they never get edited in place.

Format: **Context → Options → Decision → Consequences**. Each file is ~30 lines on purpose.

| # | Title | Status |
|---|---|---|
| [0001](0001-single-password-session-auth.md) | Single-password + session-cookie auth | Accepted |
| [0002](0002-iso-monday-week.md) | Week = ISO week starting Monday | Accepted |
| [0003](0003-availability-is-weekday-only.md) | Availability is weekday-only (no hours-of-day) in v1 | Accepted |
| [0004](0004-greedy-scheduler-over-solver.md) | Greedy most-constrained-first scheduler instead of an ILP/CP solver | Accepted |
| [0005](0005-flyway-over-hibernate-ddl.md) | Flyway owns the schema, Hibernate only validates | Accepted |
| [0006](0006-csrf-cookie-token-for-spa.md) | CSRF protection via double-submit cookie (XSRF-TOKEN) | Accepted |
| [0007](0007-modular-monolith-one-table-set-per-tool.md) | One deployable, one schema, tables prefixed per tool | Accepted |
| [0008](0008-replace-all-keyed-by-id.md) | Replace-all upserts are keyed by id, never by content | Accepted |
| [0009](0009-overnight-shifts-and-minimum-rest.md) | Overnight shifts (end ≤ start → next day) and a 10h/12h minimum-rest rule | Accepted |
| [0010](0010-staff-roles-and-senior-coverage.md) | Staff roles are an enum; a senior must be on site for every shift | Accepted |
| [0011](0011-day-notes-and-closed-days.md) | Day notes: a date can be closed, and the roster respects it | Accepted |
| [0012](0012-public-read-manager-write.md) | Viewing is public; writing is manager-only | Accepted |
| [0013](0013-month-view-read-only-summary.md) | Month view: a read-only summary over the Mondays that touch the month | Accepted |
| [0014](0014-demo-sign-in-csrf-gated.md) | Demo sign-in: a CSRF-gated button, not a weak password | Accepted |
| [0015](0015-label-presets-front-end-vocabulary.md) | Label presets: a front-end vocabulary, not a column | Accepted |
| [0016](0016-fixed-crews-shift-types.md) | Fixed crews: an optional label filter on staff | Accepted |
