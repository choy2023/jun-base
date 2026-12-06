package dev.junhub.base.shift;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One person working one template on one week.
 * The (week_start, staff, template) triple is unique: a person can't be on the same shift twice in the same week.
 * A person on two templates the same day is a rule violation, caught by RuleValidator (not a DB constraint,
 * because templates can change and we want the validator to be the single source of truth).
 */
@Entity
@Table(name = "assignment",
        uniqueConstraints = @UniqueConstraint(name = "uk_assignment", columnNames = {"week_start", "staff_id", "template_id"}),
        indexes = {
                @Index(name = "ix_assignment_week", columnList = "week_start"),
                @Index(name = "ix_assignment_staff", columnList = "staff_id")
        })
@Getter
@Setter
@NoArgsConstructor
public class Assignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ISO Monday of the scheduled week (ADR-002). */
    @NotNull
    @Column(name = "week_start", nullable = false)
    private LocalDate weekStart;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "staff_id", nullable = false)
    private Staff staff;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private ShiftTemplate template;

    /** true = placed by the auto-scheduler, false = pinned by hand. Auto mode never overwrites pinned rows. */
    @Column(name = "pinned", nullable = false)
    private boolean pinned;

    /** Set on save so the ICS export can emit a per-event identifier that stays stable across re-assignments. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
