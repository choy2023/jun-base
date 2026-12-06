-- ADR-0010: staff roles. V1 had no role column; every existing row was a real staff member before the
-- field existed, so they default to JUNIOR (not TRIAL — that would make R7 fire on every past week).
-- Stored by name, never by ordinal. The CHECK is the real guard; Hibernate only sees a VARCHAR.
ALTER TABLE staff
    ADD COLUMN role VARCHAR(16) NOT NULL DEFAULT 'JUNIOR';

ALTER TABLE staff
    ADD CONSTRAINT chk_staff_role CHECK (role IN ('TRIAL', 'JUNIOR', 'SENIOR', 'MANAGER'));
