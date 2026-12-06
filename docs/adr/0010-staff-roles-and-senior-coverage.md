# 0010 — Staff roles are an enum; a senior must be on site for every shift

**Status:** Accepted · **Date:** 2026-12-06

## Context
The shop distinguishes four roles: **trial** (new hire, not yet signed off), **junior**, **senior**, **manager**. The operating rule is not a preference — **at every moment there must be at least one senior or manager on site.** Two juniors, or a junior and a trial, closing alone is the incident the roster must make impossible.

Two design questions:

1. **How is the role stored?** Free text ("Senior", "senior", " Shift lead", a Korean equivalent) cannot be validated, sorted, or reasoned about. The user's own framing: *the UI should constrain people to valid choices, not accept arbitrary input.* So the role is a closed set with a defined order.
2. **Where is "senior always on site" enforced?** A warning in the violations list is too weak — the whole point is that auto-fill must never produce such a roster. It has to be a hard rule in both the validator (for hand-pinned weeks) and the scheduler (so it refuses the placement), exactly like R6 rest.

## Decision

### Role enum — `StaffRole`
```
TRIAL(0) < JUNIOR(1) < SENIOR(2) < MANAGER(3)
```
- Java `enum dev.junhub.base.shift.StaffRole` with `int rank` and `boolean countsAsSenior()` (SENIOR, MANAGER).
- DB column `staff.role VARCHAR(16) NOT NULL DEFAULT 'JUNIOR'` with `CHECK (role IN ('TRIAL','JUNIOR','SENIOR','MANAGER'))`. Store the name, not the ordinal — ordinals renumber the moment someone inserts a role.
- JPA: `@Enumerated(EnumType.STRING)`. Hibernate `validate` only sees the VARCHAR; the CHECK is the real guard against garbage written by hand.
- Existing rows (V1 schema had no role) default to `JUNIOR`. Migration V3.
- API: `StaffIn.role` is a required string parsed with `StaffRole.valueOf` → an unknown value is a 400 from the existing `ApiExceptionHandler` (`IllegalArgumentException`), not a 500.
- UI: a `<select>` with the four options, localised (English / Korean / Japanese each with its own shop vocabulary). Nothing else can be submitted.

Default for a new staff member is `TRIAL` in the UI (safer: a forgotten dropdown cannot silently make a junior into a senior). Existing rows get `JUNIOR` because they were real staff before the field existed and downgrading them to TRIAL would make the R7 rule fire on every past week.

### R7 — senior coverage
For every **active template** with `headcount ≥ 1` and at least one assignment, the assigned people must include **≥ 1 role with `countsAsSenior()`**.
- `R7_NO_SENIOR` — **ERROR**. Reported on the template, like R5, not on a person.
- An **empty** slot is R5's business, not R7's — no "no senior" noise for an unfilled template.
- `headcount` does not change: "need 2" still means 2 people, one of whom must be senior. (A future `min_senior_per_shift` column on the template can raise this to 2 for busy days; not now.)

### Scheduler
Slot ordering already goes most-constrained-first. The constraint count must now count **eligible seniors** separately:
- A template with 0 eligible seniors is **unfillable** on its first slot — report it, do not fill it with juniors.
- Filling slot *k* of a template: if no senior is assigned yet (k = 0, or all prior slots went to… — by construction the first slot goes to a senior when one exists), **only senior candidates are eligible**. Once a senior is in, the remaining slots are open to everyone, still least-hours-first.
- Least-hours fairness is therefore applied *within* the eligible group: seniors compete for the first slot, everyone competes for the rest. This deliberately gives seniors more hours than strict fairness would; the alternative (ignoring the role until the last slot) can strand a template with 0 seniors left.

## Consequences
- **+** A roster that leaves a junior-only close can no longer be auto-generated, and a hand-pinned one is flagged red.
- **+** Role is data: sortable, filterable, and the basis for future rules (e.g. "a trial must be scheduled with a senior, not a junior").
- **−** Existing staff become `JUNIOR` by default; the manager has to set seniors once. The SPA shows the role on every staff row so it is obvious.
- **−** A shop with a single senior who is unavailable on a day will see that day's templates reported as unfilled. That is the correct outcome, not a bug to work around in code.
