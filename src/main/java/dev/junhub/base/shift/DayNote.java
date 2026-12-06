package dev.junhub.base.shift;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A one-off date that overrides the recurring templates (ADR-0011).
 * {@code CLOSED} — no shift exists on that date. {@code NOTE} — open as usual, with a note.
 * One row per date; it is not tied to a week, which is what makes it accumulate like a calendar.
 */
@Entity
@Table(name = "day_note")
@Getter
@Setter
@NoArgsConstructor
public class DayNote {

    public enum Kind { CLOSED, NOTE }

    /** The date itself is the primary key — a day is closed or noted once, never twice. */
    @Id
    @Column(name = "day", nullable = false)
    private LocalDate day;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 8)
    private Kind kind = Kind.NOTE;

    @NotNull
    @Size(max = 200)
    @Column(name = "note", nullable = false, length = 200)
    private String note = "";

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
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
