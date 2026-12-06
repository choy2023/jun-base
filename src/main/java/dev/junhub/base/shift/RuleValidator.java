package dev.junhub.base.shift;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure functions: evaluates a week's assignments against the rules. No DB access, no Spring — trivially unit-testable.
 *
 * Rules (v1):
 *  R1 availability   — staff must be available on the shift's weekday
 *  R2 one-per-day    — a person works at most one shift per day
 *  R3 max hours      — weekly minutes must not exceed max_hours_week * 60
 *  R4 min hours      — weekly minutes should reach min_hours_week * 60 (warning, not error)
 *  R5 staffing       — every active template must have exactly headcount assignments (unfilled / overfilled)
 */
public final class RuleValidator {

    public enum Severity { ERROR, WARNING }

    public record Violation(String code, Severity severity, String message, Long staffId, Long templateId) {}

    private RuleValidator() {}

    public static List<Violation> validate(LocalDate weekStart,
                                           List<ShiftTemplate> templates,
                                           List<Assignment> assignments,
                                           Map<Long, Staff> staffById) {
        List<Violation> out = new ArrayList<>();

        // minutes per staff
        Map<Long, Integer> minutes = new HashMap<>();
        // (staffId, dayOfWeek) → count
        Map<String, Integer> perDay = new HashMap<>();
        // templateId → assigned count
        Map<Long, Integer> perTemplate = new HashMap<>();

        for (Assignment a : assignments) {
            Staff s = a.getStaff();
            ShiftTemplate t = a.getTemplate();
            int m = t.minutes();

            // R1
            if (!s.availableOn(t.getDayOfWeek())) {
                out.add(new Violation("R1_AVAILABILITY", Severity.ERROR,
                        s.getName() + " is not available on " + weekday(t.getDayOfWeek()), s.getId(), t.getId()));
            }
            // R2
            String key = s.getId() + ":" + t.getDayOfWeek();
            perDay.merge(key, 1, Integer::sum);
            if (perDay.get(key) > 1) {
                out.add(new Violation("R2_DOUBLE_DAY", Severity.ERROR,
                        s.getName() + " has more than one shift on " + weekday(t.getDayOfWeek()), s.getId(), t.getId()));
            }
            minutes.merge(s.getId(), m, Integer::sum);
            perTemplate.merge(t.getId(), 1, Integer::sum);
        }

        // R3 / R4
        for (Staff s : staffById.values()) {
            int mins = minutes.getOrDefault(s.getId(), 0);
            if (mins > s.getMaxHoursPerWeek() * 60) {
                out.add(new Violation("R3_MAX_HOURS", Severity.ERROR,
                        String.format("%s: %.1fh exceeds max %.0fh", s.getName(), mins / 60.0, (double) s.getMaxHoursPerWeek()),
                        s.getId(), null));
            }
            if (s.getMinHoursPerWeek() > 0 && mins > 0 && mins < s.getMinHoursPerWeek() * 60) {
                out.add(new Violation("R4_MIN_HOURS", Severity.WARNING,
                        String.format("%s: %.1fh below min %.0fh", s.getName(), mins / 60.0, (double) s.getMinHoursPerWeek()),
                        s.getId(), null));
            }
        }

        // R5
        for (ShiftTemplate t : templates) {
            int need = t.getHeadcount();
            int have = perTemplate.getOrDefault(t.getId(), 0);
            if (have < need) {
                out.add(new Violation("R5_UNDERSTAFFED", Severity.ERROR,
                        String.format("%s %s needs %d, has %d", weekday(t.getDayOfWeek()), label(t), need, have), null, t.getId()));
            } else if (have > need) {
                out.add(new Violation("R5_OVERSTAFFED", Severity.WARNING,
                        String.format("%s %s needs %d, has %d", weekday(t.getDayOfWeek()), label(t), need, have), null, t.getId()));
            }
        }
        return out;
    }

    /** Weekly minutes per staff id. */
    public static Map<Long, Integer> minutesPerStaff(List<Assignment> assignments) {
        Map<Long, Integer> m = new HashMap<>();
        for (Assignment a : assignments) {
            m.merge(a.getStaff().getId(), a.getTemplate().minutes(), Integer::sum);
        }
        return m;
    }

    public static String weekday(int mondayFirst) {
        return switch (mondayFirst) {
            case 0 -> "Mon"; case 1 -> "Tue"; case 2 -> "Wed"; case 3 -> "Thu";
            case 4 -> "Fri"; case 5 -> "Sat"; case 6 -> "Sun"; default -> "?";
        };
    }

    public static String label(ShiftTemplate t) {
        String time = t.getStartTime() + "-" + t.getEndTime();
        return t.getLabel() == null || t.getLabel().isBlank() ? time : t.getLabel() + " (" + time + ")";
    }
}
