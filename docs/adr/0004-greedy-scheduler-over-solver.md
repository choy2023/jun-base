# 0004 — Greedy most-constrained-first scheduler, not an ILP/CP solver

**Status:** Accepted · **Date:** 2026-12-05

## Context
Roster construction is a constraint-satisfaction problem: fill every `(template × headcount)` slot with a person who is available that weekday, is not already working that day, and does not exceed their weekly maximum — while spreading hours fairly and nudging people toward their minimum hours. The input is small: ≤ 30 staff, ≤ 20 templates, one week at a time.

## Options
1. **Off-the-shelf solver** (Timefold / Google OR-Tools / Choco). Optimal or near-optimal, handles hard+soft constraints natively, scales to thousands.
2. **Greedy with a good ordering + fairness heuristic.** Deterministic, explainable, ~150 lines, zero dependencies.
3. **Random restarts + local search on top of the greedy** (swap/move until no improvement). Better quality than pure greedy; more code.

## Decision
Option 2 now, designed so option 3 can be layered on behind the same `Scheduler.schedule(...)` signature.

## Why this is enough
- **Ordering does most of the work.** Filling the slot with the fewest eligible people first avoids the classic greedy failure where a flexible person is consumed by a popular slot and a rare slot becomes unfillable. `SchedulerTest.mostConstrainedSlotFirst_*` is the executable proof.
- **Fairness falls out of "least hours first".** Ties break toward people still under their minimum hours. `SchedulerTest.fairness_*` and `prefersStaffStillUnderTheirMinimum` pin this behaviour.
- **Unfillable slots are a feature, not a failure.** The scheduler reports them; the manager decides (hire, relax a rule, or pin someone by hand). An optimal solver would hide that decision inside a cost function.

## Consequences
- **+** No dependency, no solver warm-up, runs in microseconds for realistic sizes.
- **+** Every assignment has a one-sentence explanation ("fewest hours, available Tuesday").
- **+** Deterministic for a given seed → reproducible tests and a "re-roll" button that changes the seed.
- **−** Not optimal. A pathological rule set (many overlapping partial-availability patterns) can leave slots unfilled that a solver would fill. Mitigation: the UI shows the unfilled list and the manager pins; v2 may add a local-search pass.
- **−** Pinned (manual) assignments are treated as hard constraints and the greedy fills around them — correct, but it means a bad pin can make the rest infeasible. The validator surfaces that immediately.
