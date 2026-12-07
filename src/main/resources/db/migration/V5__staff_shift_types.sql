-- ADR-0016: fixed crews. A staff member can be restricted to certain shift labels (e.g. opening only,
-- late only). Empty array = any shift, which is what every existing row gets, so nothing changes until
-- a manager sets it. Keys are the front-end vocabulary from ADR-0015 (opening, middle, close, late,
-- open, weekend) plus any custom label text; a template with no label is open to everyone.
-- Element types and lengths are enforced by the request DTO (List<String>, @Size), not here: PostgreSQL
-- rejects subqueries inside CHECK constraints, so this only pins the column to an array.

ALTER TABLE staff
    ADD COLUMN shift_types JSONB NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE staff
    ADD CONSTRAINT chk_staff_shift_types CHECK (jsonb_typeof(shift_types) = 'array');
