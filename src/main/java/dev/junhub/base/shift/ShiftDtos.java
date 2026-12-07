package dev.junhub.base.shift;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Wire shapes for the shift tool. Records keep the API surface explicit and immutable. */
public final class ShiftDtos {

    private ShiftDtos() {}

    /** id is null for a new row; a non-null id updates that row. Rows whose id is absent from the payload are deleted. */
    public record StaffIn(
            Long id,
            @NotBlank @Size(max = 60) String name,
            @NotNull @Min(0) @Max(80) Integer maxHoursPerWeek,
            @NotNull @Min(0) @Max(80) Integer minHoursPerWeek,
            @NotNull @Size(min = 7, max = 7) List<Boolean> availability,
            Boolean active,
            @NotBlank String role,
            @Size(max = 12) List<@Size(max = 40) String> shiftTypes) {}

        public record StaffOut(Long id, String name, int maxHoursPerWeek, int minHoursPerWeek,
                           List<Boolean> availability, boolean active, StaffRole role, List<String> shiftTypes) {}

    public record TemplateIn(
            Long id,
            @NotNull @Min(0) @Max(6) Integer dayOfWeek,
            @NotNull LocalTime startTime,
            @NotNull LocalTime endTime,
            @NotNull @Min(1) @Max(20) Integer headcount,
            @Size(max = 40) String label,
            Boolean active) {}

    public record TemplateOut(Long id, int dayOfWeek, LocalTime startTime, LocalTime endTime,
                              int headcount, String label, boolean active) {}

    public record AssignmentIn(@NotNull Long staffId, @NotNull Long templateId, boolean pinned) {}

    public record AssignmentOut(Long id, Long staffId, String staffName, Long templateId, int dayOfWeek,
                                LocalTime startTime, LocalTime endTime, int minutes, String label, boolean pinned) {}

    /** A one-off date note (ADR-0011). kind = CLOSED | NOTE. */
    public record DayNoteOut(LocalDate day, String kind, String note) {}

    public record DayNoteIn(@NotNull LocalDate day, @NotBlank String kind, @Size(max = 200) String note) {}

    public record DayNotesView(List<DayNoteOut> notes) {}

    /** Response of PUT day-notes: what was saved, and how many assignments a CLOSED day removed. */
    public record DayNotesResult(List<DayNoteOut> notes, int removedAssignments) {}

    public record WeekView(LocalDate weekStart, List<AssignmentOut> assignments, List<RuleValidator.Violation> violations,
                           int requiredSlots, int filledSlots, List<DayNoteOut> dayNotes) {}

    /**
     * Month view (ADR-0013): read-only summary over the Mondays that touch the month. Violations are
     * deliberately absent, they are a week-level concern and the week view owns them.
     */
    public record MonthStaff(Long staffId, String name, String role, int minutes, int shifts) {}

    /** One assignment flattened onto a calendar date, the month grid needs the date, not the week offset. */
    public record MonthAssignment(Long id, LocalDate date, Long staffId, String staffName, int minutes, String label,
                                  LocalTime startTime, LocalTime endTime, boolean pinned) {}

    public record MonthView(LocalDate month, List<LocalDate> weeks, List<MonthAssignment> assignments,
                           List<DayNoteOut> dayNotes, List<MonthStaff> staff, int totalMinutes) {}
}
