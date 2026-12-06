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
import java.time.LocalDate;
import java.time.LocalDateTime;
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

    /**
     * end_time <= start_time means the shift ends the NEXT day (ADR-0009). "22:00–02:00" is one 4h shift
     * that starts on day_of_week; equal times is a 24h shift. Nothing legitimate ends at its own start
     * on the same day, so the encoding is unambiguous without a boolean column.
     */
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

    /** true when this shift crosses midnight (end_time <= start_time). */
    public boolean endsNextDay() {
        return !endTime.isAfter(startTime);
    }

    /** Shift length in minutes, including the +24h for overnight shifts. Never negative. */
    public int minutes() {
        long m = Duration.between(startTime, endTime).toMinutes();
        if (m <= 0) {
            m += 24 * 60;
        }
        return (int) m;
    }

    /** The instant this shift starts, for the week whose Monday is {@code weekStart}. */
    public LocalDateTime startDateTime(LocalDate weekStart) {
        return weekStart.plusDays(dayOfWeek).atTime(startTime);
    }

    /** The instant this shift ends — next calendar day for overnight shifts. The ONLY place the +1 day lives. */
    public LocalDateTime endDateTime(LocalDate weekStart) {
        return startDateTime(weekStart).plusMinutes(minutes());
    }
}
