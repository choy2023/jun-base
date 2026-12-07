# 0016: Fixed crews as an optional label filter on staff

**Status:** Accepted · **Date:** 2026-12-06

## Context
Auto-fill spreads hours by giving the next shift to whoever has the least. That mixes opening and late shifts across the week for the same person, which is fair on hours but ignores how a shop actually runs: some people open, some close, and a body on a late shift does not want to be told it is opening tomorrow. JUN asked for the crews to be fixed and the planner to respect it.

## Decision
`staff.shift_types` (jsonb array of label keys, max 12, each ≤ 40 chars). A staff member can only be placed on a template whose label is in their list. **Empty means any shift**, so every existing row is unaffected until a manager sets it. A template with no label is open to everyone regardless. Keys are the ADR-0015 vocabulary (opening, middle, close, late, open, weekend) plus any custom label text; comparison is on the stored key, never the translated word.

Enforced in one place, `Scheduler.eligible()`, which already gates availability, one-shift-a-day, hours and rest. The validator does not check it: a pinned row that breaks it is the manager's explicit choice, same as pinning someone on their day off (R1 does flag that one; this one does not get a rule, on purpose, until someone needs it).

UI: a chip row per staff member in the sidebar, built from every label currently on a template plus the presets. Clicking a chip toggles it and saves the whole staff list (the staff endpoint is an upsert, so `toStaffIn` must carry `shiftTypes` or every PUT from another control would wipe it; that was the one trap in this change).

## Consequences
- **+** Fixed crews without touching the scheduler's fairness logic; it simply has fewer people per slot.
- **+** Backwards compatible: no restriction = exactly the old behaviour.
- **−** A label that is on a template but on nobody's list makes that template unfillable; the slot shows as under-staffed, which is the right place to notice.
- **−** Restricting by label means a custom label spelled two ways ("Open" vs "open") is two crews. The select in the template form (ADR-0015) is what prevents that in practice.
- Why not day-of-week availability: a person may be free Wednesday but only for the opening; availability is a 7-bit weekday mask and cannot say that.
