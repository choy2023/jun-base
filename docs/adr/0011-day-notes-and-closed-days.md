# 0011 — Day notes: a date can be closed, and the roster respects it

**Status:** Accepted · **Date:** 2026-12-06

## Context
Templates are *recurring* — "every Tuesday 17:00–22:00, need 2". A real shop also has **one-off days**: public holidays (closed), a private function (closed), a day the manager wants a note on ("stocktake — only seniors"). Without a model for these, the only way to not schedule Christmas is to deactivate every Tuesday template, schedule, and reactivate — which breaks the audit trail and is exactly the kind of manual state the tool exists to remove.

The user's framing: *make the roster like a calendar — holidays and exceptions accumulate alongside the weeks, they don't evaporate.*

## Decision

### Table — `day_note` (one row per date)
```
day_note (
  day         DATE PRIMARY KEY,
  kind        VARCHAR(8) NOT NULL CHECK (kind IN ('CLOSED','NOTE')),
  note        VARCHAR(200) NOT NULL DEFAULT '',
  created_at  TIMESTAMPTZ NOT NULL,
  updated_at  TIMESTAMPTZ NOT NULL
)
```
- `kind = CLOSED` — the shop is shut. **No shift exists on that date**, whatever the templates say.
- `kind = NOTE` — the shop opens normally; the note is shown on that day in the grid and in ICS (`DESCRIPTION`).
- One row per date: a day is either closed or has a note, not both. Closing a day that had a note replaces it.
- Not linked to a week. A note on 2026-12-25 stays there for as long as the row exists — that is the "accumulation".

### Semantics — what CLOSED changes, and what it deliberately does not
| Concern | Behaviour |
|---|---|
| **Which shifts the day has** | A template whose `day_of_week` matches a CLOSED date in the week being viewed is **not an active template for that week**. It still exists; it is simply not offered. |
| **R5 under/over-staffing** | Computed over the week's *effective* templates, so a closed Friday does not show "Friday needs 2, has 0". |
| **R1–R4, R6, R7** | Unchanged in logic. They look at assignments; a CLOSED day has none (see below). |
| **Scheduler** | Receives the effective template list. It cannot place anyone on a closed day because there is no slot to place them into. |
| **Hand-placing on a closed day** | `PUT /week` with an assignment whose date is CLOSED → **400** `"{date} is closed"`. Pinned rows are no exception — the `+` button on a closed cell is disabled in the SPA. |
| **Setting CLOSED on a day that already has assignments** | The service **deletes those assignments in the same transaction** before saving the note, and the API response reports how many. Keeping them would make the week view show shifts on a day the shop is shut. |
| **Removing CLOSED** | Assignments are **not** resurrected. The day reverts to its templates; the manager runs auto-fill or places by hand. (Restoring deleted rows would require soft-deletes — not worth it for a 1-day operation.) |
| **Minimum hours (R4)** | Still measured against the *staff member's* `min_hours_week`. A closed day lowers everyone's hours; if that trips R4 it is a warning, which is the correct signal ("this week is short"). |
| **ICS** | Nothing to export for a closed day. A `NOTE` day with assignments adds the note as a `DESCRIPTION` line on those events. |

### Why not per-template overrides ("this Friday only, open till 02:00")?
It is a real need, but a different one: it is a **shift** exception, not a **day** exception. It would need its own table keyed by (date, template) with start/end/headcount columns, its own merge rules into the effective template list, and its own ICS handling. Closed + note covers the public-holiday case — the one that recurs every year — with one row and no merge logic. Shift overrides can be ADR-0012 if the user asks for them; the `effectiveTemplates(weekStart)` seam is where they would plug in.

### Determinism
`effectiveTemplates(weekStart)` is a pure function of (all active templates, the set of CLOSED dates in that week). Same inputs → same list → same R5 output and same scheduler result. It is tested directly.

## Consequences
- **+** Holidays are data: enter 12/25 once, every future week that contains it is correct.
- **+** The grid can shade closed days, so a glance explains why Friday is empty.
- **−** Deleting assignments when a day is closed is destructive. It is explicit (the response says `removedAssignments: N`) and the SPA asks for confirmation when N > 0.
- **−** No "why is it closed" beyond the free-text note — fine for a shop; a multi-site org would want a reason code.
