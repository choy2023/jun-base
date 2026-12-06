# 0008 — Replace-all upserts are keyed by id, never by content

**Status:** Accepted · **Date:** 2026-12-06 · **Supersedes:** the first `replaceTemplates`/`replaceStaff` draft

## Context
The staff and template editors send the *whole* list on every save (replace-all semantics — the client owns the full set, so there is no per-row PATCH choreography). The first implementation matched incoming rows to existing ones by a **content key** (`name` for staff; `day|start|end|label` for templates) to decide "update vs insert vs delete".

## What went wrong
Two templates can legitimately have the same content key (the UI lets you add "Mon 09:00–17:00 Open" twice — e.g. headcount 1 and 2 for different skill levels). A `HashMap<contentKey, Entity>` then **silently drops all but one**, so:

- `PUT [X]` against DB rows `{X#1, X#5}` deletes only `#5` (the map's sole value for that key) and keeps `#1` → the response says one row, the DB has two.
- `PUT []` leaves the orphan behind.

Nothing errors; the UI just disagrees with the server on the next GET. Classic "works in tests, drifts in prod" bug — the H2 test used distinct keys and never saw it.

## Decision
The wire DTOs carry an optional `id`:
- `id == null` → insert
- `id != null` and present in DB → update that row
- `id != null` and **not** in DB → `404` (the client is stale; do not silently insert a duplicate)
- ids present in DB but absent from the payload → delete

`deleteAllById(...)` is followed by `flush()` so the deletes reach the DB before Hibernate's insert queue runs.

## Consequences
- **+** Replace-all is now genuinely idempotent: `PUT [a,b]` twice = 2 rows, not 4; the regression test (`ReplaceTemplatesTest`) pins it.
- **+** Renaming a staff member no longer deletes-and-recreates them (which cascaded their assignments).
- **+** The same rule generalises to every future tool's replace-all endpoint — write it once here, cite it later.
- **−** The client must echo ids. The SPA already has them from the last GET; a stale id is surfaced as a 404, which is the correct failure.
