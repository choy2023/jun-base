-- jun-base V1: shift-planner schema
-- Decisions: identity PKs, jsonb for availability, ISO-Monday week_start, unique (week, staff, template).

CREATE TABLE staff (
    id              BIGSERIAL PRIMARY KEY,
    name            VARCHAR(60)  NOT NULL,
    max_hours_week  INT          NOT NULL DEFAULT 40 CHECK (max_hours_week BETWEEN 0 AND 80),
    min_hours_week  INT          NOT NULL DEFAULT 0  CHECK (min_hours_week BETWEEN 0 AND 80),
    availability    JSONB        NOT NULL DEFAULT '[true,true,true,true,true,true,true]'::jsonb,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_availability_len CHECK (jsonb_array_length(availability) = 7),
    CONSTRAINT chk_hours_range     CHECK (min_hours_week <= max_hours_week)
);

CREATE TABLE shift_template (
    id              BIGSERIAL PRIMARY KEY,
    day_of_week     INT          NOT NULL CHECK (day_of_week BETWEEN 0 AND 6),
    start_time      TIME         NOT NULL,
    end_time        TIME         NOT NULL,
    headcount       INT          NOT NULL DEFAULT 1 CHECK (headcount BETWEEN 1 AND 20),
    label           VARCHAR(40),
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_shift_order CHECK (end_time > start_time)
);

CREATE TABLE assignment (
    id              BIGSERIAL PRIMARY KEY,
    week_start      DATE         NOT NULL,
    staff_id        BIGINT       NOT NULL REFERENCES staff (id) ON DELETE CASCADE,
    template_id     BIGINT       NOT NULL REFERENCES shift_template (id) ON DELETE CASCADE,
    pinned          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_assignment UNIQUE (week_start, staff_id, template_id)
);

CREATE INDEX ix_assignment_week  ON assignment (week_start);
CREATE INDEX ix_assignment_staff ON assignment (staff_id);
