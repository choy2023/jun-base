package dev.junhub.base.shift;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A person that can be assigned to shifts.
 * availability: 7 booleans, Monday-first (ADR-003). Hours-of-day availability is deliberately out of scope for v1.
 */
@Entity
@Table(name = "staff")
@Getter
@Setter
@NoArgsConstructor
public class Staff {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Size(max = 60)
    @Column(name = "name", nullable = false, length = 60)
    private String name;

    /** Soft cap the scheduler tries to respect; rule validation flags a breach but does not block a manual pin. */
    @NotNull
    @Min(0)
    @Max(80)
    @Column(name = "max_hours_week", nullable = false)
    private int maxHoursPerWeek = 40;

    /** Minimum weekly hours the scheduler tries to give (0 = no minimum). */
    @NotNull
    @Min(0)
    @Max(80)
    @Column(name = "min_hours_week", nullable = false)
    private int minHoursPerWeek = 0;

    /** Monday..Sunday. Stored as a JSON array of 7 booleans. */
    @NotNull
    @Size(min = 7, max = 7)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "availability", nullable = false, columnDefinition = "jsonb")
    private List<Boolean> availability = new ArrayList<>(List.of(true, true, true, true, true, true, true));

    @NotNull
    @Column(name = "active", nullable = false)
    private boolean active = true;

    /** Closed set, ordered TRIAL < JUNIOR < SENIOR < MANAGER (ADR-0010). Persisted by name. */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    private StaffRole role = StaffRole.JUNIOR;

    public boolean isSenior() {
        return role != null && role.countsAsSenior();
    }

    /**
     * Shift labels this person works (ADR-0016, fixed crews). Empty = any shift. A template with no label
     * is open to everyone regardless. Compared on the stored key, so the vocabulary stays language-neutral.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "shift_types", nullable = false, columnDefinition = "jsonb")
    private List<String> shiftTypes = new ArrayList<>();

    public boolean worksLabel(String label) {
        return label == null || label.isBlank() || shiftTypes == null || shiftTypes.isEmpty()
                || shiftTypes.contains(label);
    }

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

    public boolean availableOn(int dayOfWeekMondayFirst) {
        return dayOfWeekMondayFirst >= 0 && dayOfWeekMondayFirst < 7
                && availability != null && availability.size() == 7 && Boolean.TRUE.equals(availability.get(dayOfWeekMondayFirst));
    }
}
