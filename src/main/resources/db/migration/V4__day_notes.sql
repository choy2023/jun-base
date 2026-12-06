-- ADR-0011: one-off days. CLOSED = the shop is shut on that date regardless of templates; NOTE = open, with a
-- note shown on the grid and in ICS. One row per date — a day is either closed or has a note, not both.
CREATE TABLE day_note (
    day         DATE PRIMARY KEY,
    kind        VARCHAR(8)  NOT NULL CHECK (kind IN ('CLOSED', 'NOTE')),
    note        VARCHAR(200) NOT NULL DEFAULT '',
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL
);
