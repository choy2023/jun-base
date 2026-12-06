# 0015: Label presets are a front-end vocabulary, not a column

**Status:** Accepted · **Date:** 2026-12-06

## Context
`shift_template.label` is a free-text `varchar(40)` that the week view only shows in a tooltip. Managers write "Opening", "오프닝", "open", "OP" for the same thing, so nothing can colour or group by it. The roadmap item was "shift labels as a preset list with colours". The obvious implementation, an enum column, is wrong for this codebase: it needs a migration, it fixes the vocabulary in the database, and it forces a language choice on the stored value.

## Decision
- **The column stays a string.** Presets are a fixed list of English keys known to the SPA (`LABEL_PRESETS = opening · middle · close · late · open · weekend`). The template form offers them in a `<select>` plus "No label" and "Custom…"; custom keeps the free-text input.
- **Stored value = the key**, so the DB is language-neutral (ADR-0003's spirit: options, not prose). The translated word comes from the dictionary at render time (`label.opening` → 오프닝 / オープニング / Opening). A value that is not a preset key is still valid and renders as a plain label with the neutral colour.
- **Colour is the only server-free signal.** `.lb-opening` etc. on the chip; the month grid gets a dot of the same hue. Unknown labels get no class.
- No API change: `TemplateIn.label` / `TemplateOut.label` are unchanged, so existing rows and the e2e suite are untouched.

## Consequences
- **+** Zero migration, zero API churn, existing data valid on day one.
- **+** The same row reads "오프닝" to a Korean manager and "Opening" to an English one.
- **−** The preset list lives in JS, not the DB; adding one is a front-end deploy. Acceptable: it is a vocabulary, not data.
- **−** A typo in a custom label never becomes a preset colour. That is the feature, not a bug.
- If a later feature needs server-side grouping by label (payroll by shift type), the keys are stable and can be recognised there without a migration.
