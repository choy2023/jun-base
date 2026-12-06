# 0005 — Flyway owns the schema; Hibernate only validates

**Status:** Accepted · **Date:** 2026-12-05

## Context
Nice Chicken uses `spring.jpa.hibernate.ddl-auto=update`, letting Hibernate alter production tables on boot. That is convenient for one developer and dangerous in general: silent column drops, no review, no rollback path, and the "real" schema lives nowhere readable.

## Decision
Schema is defined in versioned SQL under `src/main/resources/db/migration/V<n>__<name>.sql` and applied by Flyway on startup. Hibernate runs with `ddl-auto=validate`: if an entity and the schema disagree, the app refuses to start.

## Consequences
- **+** Every schema change is a reviewed diff in git; `flyway_schema_history` records what ran and when.
- **+** CHECK constraints, partial indexes and other DB features Hibernate's generator would not emit are first-class (e.g. `jsonb_array_length(availability) = 7`).
- **−** Two places to touch for a column (entity + migration). Acceptable — that friction is the point.
- **−** Tests run on H2 where the PostgreSQL SQL is not valid, so tests use `ddl-auto=create-drop` instead of Flyway. The PostgreSQL path is therefore exercised only against the real DB (docker compose). Mitigation: a smoke test boots the prod profile against Testcontainers in CI (planned).
