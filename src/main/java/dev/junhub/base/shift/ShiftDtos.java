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
            @NotBlank String role) {}

    public record StaffOut(Long id, String name, int maxHoursPerWeek, int minHoursPerWeek,
                           List<Boolean> availability, boolean active, StaffRole role) {}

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

    public record WeekView(LocalDate weekStart, List<AssignmentOut> assignments, List<RuleValidator.Violation> violations,
                           int requiredSlots, int filledSlots) {}
}
