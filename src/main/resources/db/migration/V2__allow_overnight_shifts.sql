-- ADR-0009: a shift may cross midnight. end_time <= start_time now means "ends the next day",
-- so the same-day ordering constraint from V1 has to go. The application layer (ShiftTemplate.minutes())
-- is the single place that interprets the encoding; the DB stays agnostic on purpose.
ALTER TABLE shift_template DROP CONSTRAINT chk_shift_order;
