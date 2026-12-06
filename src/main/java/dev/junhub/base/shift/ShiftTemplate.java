package dev.junhub.base.shift;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;

/**
 * A recurring weekly staffing requirement, e.g. "Tuesday 17:00-22:00, need 2 people".
 * Applies to every week; a week is the unit of scheduling (ADR-002).
 */
@Entity
@Table(name = "shift_template")
@Getter
@Setter
@NoArgsConstructor
public class ShiftTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 0 = Monday … 6 = Sunday. */
    @NotNull
    @Min(0)
    @Max(6)
    @Column(name = "day_of_week", nullable = false)
    private int dayOfWeek;

    @NotNull
    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    /** Must be after startTime (same-day shifts only in v1 — no overnight). Enforced by a DB CHECK too. */
    @NotNull
    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @NotNull
    @Min(1)
    @Max(20)
    @Column(name = "headcount", nullable = false)
    private int headcount = 1;

    @Size(max = 40)
    @Column(name = "label", length = 40)
    private String label;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    /** Shift length in minutes (0 if misconfigured). */
    public int minutes() {
        long m = Duration.between(startTime, endTime).toMinutes();
        return m < 0 ? 0 : (int) m;
    }
}
