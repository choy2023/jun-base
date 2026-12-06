# 0003 — Availability is weekday-only in v1

**Status:** Accepted · **Date:** 2026-12-05

## Context
A person's availability can be modelled at three granularities: per weekday ("no Tuesdays"), per time window on a weekday ("Tuesdays only after 17:00"), or arbitrary intervals. Finer models are more expressive and exponentially more UI work.

## Decision
v1 stores `availability: boolean[7]` (Monday-first). A person is eligible for a template iff `availability[template.dayOfWeek]` is true.

## Consequences
- **+** The staff editor is a 7-toggle row; CSV import is one column of `YYNYNYY`.
- **+** Scheduler eligibility check is one array lookup.
- **−** "Can work Tuesday but not Tuesday evenings" is not expressible — that person is simply marked unavailable on Tuesday and the manager pins around it.
- **→** If needed, add `unavailable_windows jsonb` on `staff` (list of `{day, from, to}`) and extend `Scheduler.eligible`. Additive migration, no change to the slot ordering.
