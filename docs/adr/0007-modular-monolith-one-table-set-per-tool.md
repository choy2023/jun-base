# 0007 — Modular monolith; one schema, table names prefixed per tool

**Status:** Accepted · **Date:** 2026-12-05

## Context
jun-base is a hub for *several* small stateful tools (shift-planner first, more later). Each tool needs persistence. The question is how many deployables and schemas that implies.

## Options
1. **One service + one database per tool.** Strong isolation, 3× the Docker/nginx/Cloudflare plumbing, and each tool is ~500 lines.
2. **One Spring Boot app, one PostgreSQL database, tables named per tool** (`staff`, `assignment` today; `budget_*`, `todo_*` tomorrow), code organised in one package per tool.
3. **One app, one schema *per tool* inside the same database.** Isolation in naming without extra containers.

## Decision
Option 2, with a rule: **a tool's package must not import another tool's package.** Cross-tool reuse goes through `common/`. If a tool ever needs another's tables, that is the signal to extract it.

## Consequences
- **+** One container, one compose file, one tunnel route prefix, one deploy command.
- **+** Package boundary (`dev.junhub.base.<tool>`) is the module boundary; a one-line ArchUnit test can enforce it.
- **−** No runtime isolation: a runaway query in one tool affects all. Acceptable for single-user internal tools.
- **−** Migrations are global. Mitigation: Flyway version numbers are shared but each migration file touches one tool's tables and is named for it (`V2__budget_envelopes.sql`).
