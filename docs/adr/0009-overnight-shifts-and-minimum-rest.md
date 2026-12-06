# 0009 — Overnight shifts and a minimum rest between them

**Status:** Accepted · **Date:** 2026-12-06 · **Supersedes:** the "same-day shifts only" v1 limit (README, ShiftTemplate.minutes())

## Context
ADR-0003 scoped v1 to shifts that start and end on the same calendar day. The real roster this tool is for (a fried-chicken shop) runs a closing shift that ends at 02:00. The user worked around the limitation by splitting it into two templates — `10:00–23:59` and `00:00–02:00` — and the auto-fill then produced nonsense:

- The two halves are unrelated rows, so the scheduler saw them as two independent slots and could hand the `00:00–02:00` half to *someone else*.
- `ShiftTemplate.minutes()` returned `0` for any `end < start` (`m < 0 ? 0`), so an overnight template, if it had been allowed, would have counted as zero hours for max/min rules and fairness.
- ICS would emit two VEVENTs split at midnight.

Splitting at midnight is the wrong model. A shift that crosses midnight is **one shift that starts on day D and ends on day D+1**.

## Decision

### 1. Overnight encoding
`start_time` and `end_time` stay `LocalTime` columns. **`end_time <= start_time` means "ends the next day".** No schema change, no boolean column — the encoding is unambiguous (`22:00–02:00`, `10:00–10:00` is a 24h shift; nothing legitimate ends exactly at its own start on the same day).

`ShiftTemplate` gains:
- `endsNextDay()` — `!endTime.isAfter(startTime)`
- `minutes()` — `Duration` with `+24h` when overnight (fixes the silent 0)
- `startDateTime(LocalDate shiftDate)` / `endDateTime(LocalDate shiftDate)` — the two instants on the timeline, the only place the +1 day is applied

Every rule that cares about *time* uses these; every rule that cares about the *day* (R2 one-per-day, availability R1) keeps using the start date — a 22:00–02:00 shift belongs to the day it starts.

### 2. Minimum rest (R6)
The concrete hazard the user named: closing until 02:00 and then opening at 10:20 is an 8h20m gap. Two severities, both measured **from the end of one shift to the start of the next** for the same person, across the week boundary too:

| gap | code | severity |
|---|---|---|
| `< 10h` | `R6_REST` | ERROR — the scheduler treats it as a hard constraint and will leave a slot unfilled rather than create it |
| `< 12h` | `R6_REST_SHORT` | WARNING — allowed, but the scheduler penalises it when choosing between otherwise-equal candidates |

10h and 12h are constants in `RuleValidator` so the shop can tune them. With those numbers: `02:00 → 10:20` (8h20m) is an error; `22:00 → 10:20` (12h20m) is fine.

### 3. Scheduler
`eligible()` adds the rest check against the shifts the candidate already has **on the adjacent days** (previous day's shifts that end after midnight, this day's shifts, and the next day's — the overnight case means a shift on day D can conflict with one on D+2 only if D+1 is 24h+; we check D−1, D, D+1 which covers every real shift length). The penalty version feeds the tie-break comparator.

### 4. ICS
`DTEND` is `endDateTime(...)`, i.e. the next day's date for overnight shifts. One VEVENT, correct duration, `TZID` unchanged.

## Consequences
- **+** One template = one shift, however it crosses midnight. No split, no cross-midnight pairing logic.
- **+** Fixing `minutes()` makes overnight hours count toward max/min and fairness for the first time.
- **+** R6 directly encodes the one safety rule that matters most in hospitality.
- **−** `end <= start` is now *meaningful*; a template with equal times is a 24h shift, not a validation error. The SPA explains this next to the time inputs.
- **−** Validation must reject `end == start` only when the user did not mean 24h — we accept equal times and show the resolved length live ("8h · ends next day") so it is never a surprise.
