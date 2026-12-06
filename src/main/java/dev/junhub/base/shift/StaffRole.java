package dev.junhub.base.shift;

/**
 * Staff role with a defined order (ADR-0010). Stored by NAME in the database — the ordinal is only for
 * comparisons in code and must never be persisted, because inserting a role would renumber every row.
 */
public enum StaffRole {
    TRIAL(0),
    JUNIOR(1),
    SENIOR(2),
    MANAGER(3);

    private final int rank;

    StaffRole(int rank) {
        this.rank = rank;
    }

    /** Higher is more senior. Use for sorting / "at least" comparisons. */
    public int rank() {
        return rank;
    }

    /** R7: at least one of these must be on site for every shift. */
    public boolean countsAsSenior() {
        return this == SENIOR || this == MANAGER;
    }

    /** Tolerant parse for API input: case-insensitive, trims; throws IllegalArgumentException on garbage (→ 400). */
    public static StaffRole parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("role is required");
        }
        return valueOf(value.trim().toUpperCase());
    }
}
