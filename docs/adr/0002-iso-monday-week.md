# 0002 — Week = ISO week starting Monday

**Status:** Accepted · **Date:** 2026-12-05

## Context
Assignments need a "which week" key. NZ payroll weeks and most rota tools start Monday; some start Sunday (US convention).

## Decision
`assignment.week_start` is the **Monday** `DATE` of the ISO week. All API parameters that name a week accept any date inside it and normalise with `previousOrSame(MONDAY)`.

## Consequences
- **+** One canonical key; no ambiguity at Sunday/Midnight boundaries.
- **+** ICS export computes each event's date as `week_start + day_of_week` — no per-row dates stored.
- **−** A "Sunday-first" display is a frontend concern only; the backend never needs to know.
