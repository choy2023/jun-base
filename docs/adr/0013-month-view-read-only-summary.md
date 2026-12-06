# 0013 — Month view is a read-only summary over the Mondays that touch the month

**Status:** Accepted · **Date:** 2026-12-06

## Context
Weeks accumulate forever (ADR-0002), but the only way to see them was one week at a time. A manager wants "how many hours did JUN do in December" and "is Christmas covered" without clicking through five weeks. The month view is the third roadmap item after senior cover (0010) and day notes (0011).

## Decision
- **`GET /api/shift/month?month=yyyy-MM`** returns `MonthView{ month, weeks[], assignments[], dayNotes[], staff[], totalMinutes }`.
- **`weeks` = the Mondays whose week intersects the month** (`ShiftService.mondaysCovering`, pure, 4–6 entries). The grid must *cover dates*, so it opens on the Monday of the week containing the 1st — e.g. Dec 2026 opens on Mon Nov 30, Jan 2027 on Mon Dec 28, Feb 2026 on Mon Jan 26. The unit test `MonthViewTest` pins this; I wrote "four weeks for Feb 2026" first and the test corrected me.
- **Assignments are flattened onto calendar dates** (`MonthAssignment.date = weekStart + dayOfWeek`) rather than shipping `AssignmentOut` + a week index — the grid needs the date, and deriving it client-side from an offset is a bug waiting to happen.
- **No violations in the month view.** R5/R6/R7 are week-scoped and the week view owns them; shipping a half-correct list here would be worse than none.
- **Per-staff totals** (`minutes`, `shifts`) are summed server-side over the same rows — one source of truth. Inactive staff are omitted.
- Read-only: there is no edit affordance in the month grid. Clicking through to the week is the edit path. Public read per ADR-0012.
- **Frontend:** a Week/Month segmented toggle next to the week navigator; in month mode the sidebar drops below the calendar (`body.month-mode`) so the 7-column grid gets the full card width, the `type=date` input swaps for `type=month`, and the edit-only buttons hide.

## Consequences
- **+** "Hours this month per person" is one click; closed days (0011) show as hatched cells.
- **+** The same `mondaysCovering` rule answers "which weeks does this month overlap" for anything later (payroll export, month ICS).
- **−** A month that spans six Mondays (Aug 2026) makes tall rows; accepted, it mirrors paper rosters.
- **−** Totals ignore `maxHoursPerWeek` by design — weekly caps stay in the week view where R4 lives.
