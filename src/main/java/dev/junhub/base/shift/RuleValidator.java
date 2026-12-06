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
 *  R6 rest            — the gap between the END of one shift and the START of the next for the same person
 *                       (ADR-0009): < REST_ERROR_HOURS is an error, < REST_WARN_HOURS a warning. Measured on the
 *                       absolute timeline, so it also catches Sun-night → Mon-morning when the caller passes
 *                       neighbouring weeks' assignments in.
 */
public final class RuleValidator {

    public enum Severity { ERROR, WARNING }

    /**
     * {@code message} is an English human-readable fallback; the client renders from {@code code} + the
     * structured fields so it can localise (KO/JA) without parsing English prose.
     * {@code detail} carries the numbers a template needs, keyed per code: hours (R3/R4), need/have (R5),
     * fromDay/toDay/fromTime/toTime/gapMinutes (R6).
     */
    public record Violation(String code, Severity severity, String message, Long staffId, Long templateId,
                            String staffName, java.util.Map<String, Object> detail) {

        public Violation(String code, Severity severity, String message, Long staffId, Long templateId) {
            this(code, severity, message, staffId, templateId, null, java.util.Map.of());
        }

        public static Violation of(String code, Severity severity, String message, Long staffId, Long templateId,
                                   String staffName, java.util.Map<String, Object> detail) {
            return new Violation(code, severity, message, staffId, templateId, staffName, detail);
        }
    }

    /** Below this many hours between shifts is a hard error (ADR-0009). Tune per shop. */
    public static final int REST_ERROR_HOURS = 10;
    /** Below this many hours is a warning — allowed, but the scheduler avoids it when it can. */
    public static final int REST_WARN_HOURS = 12;

    private RuleValidator() {}

    /**
     * @param assignments may contain rows from neighbouring weeks; only rows whose weekStart equals
     *                    {@code weekStart} are evaluated for R1–R5, while R6 (rest) looks at all of them so a
     *                    Sunday-night → Monday-morning collision across the boundary is caught (ADR-0009).
     */
    public static List<Violation> validate(LocalDate weekStart,
                                           List<ShiftTemplate> templates,
                                           List<Assignment> assignments,
                                           Map<Long, Staff> staffById) {
        List<Violation> out = new ArrayList<>();
        // R6 — every pair of the same person's shifts, on the absolute timeline (so overnight and week
        // boundaries are just timestamps). Sorted per person so only neighbours need checking.
        out.addAll(restViolations(assignments));
        List<Assignment> thisWeek = new ArrayList<>();
        for (Assignment a : assignments) {
            if (weekStart.equals(a.getWeekStart())) {
                thisWeek.add(a);
            }
        }
        assignments = thisWeek;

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
                out.add(Violation.of("R1_AVAILABILITY", Severity.ERROR,
                        s.getName() + " is not available on " + weekday(t.getDayOfWeek()), s.getId(), t.getId(), s.getName(),
                        java.util.Map.of("day", t.getDayOfWeek(),"label", t.getLabel() == null ? "" : t.getLabel())));
            }
            // R2
            String key = s.getId() + ":" + t.getDayOfWeek();
            perDay.merge(key, 1, Integer::sum);
            if (perDay.get(key) > 1) {
                out.add(Violation.of("R2_DOUBLE_DAY", Severity.ERROR,
                        s.getName() + " has more than one shift on " + weekday(t.getDayOfWeek()), s.getId(), t.getId(), s.getName(),
                        java.util.Map.of("day", t.getDayOfWeek())));
            }
            minutes.merge(s.getId(), m, Integer::sum);
            perTemplate.merge(t.getId(), 1, Integer::sum);
        }

        // R3 / R4
        for (Staff s : staffById.values()) {
            int mins = minutes.getOrDefault(s.getId(), 0);
            if (mins > s.getMaxHoursPerWeek() * 60) {
                out.add(Violation.of("R3_MAX_HOURS", Severity.ERROR,
                        String.format("%s: %.1fh exceeds max %.0fh", s.getName(), mins / 60.0, (double) s.getMaxHoursPerWeek()),
                        s.getId(), null, s.getName(), java.util.Map.of("hours", mins / 60.0, "limit", s.getMaxHoursPerWeek())));
            }
            if (s.getMinHoursPerWeek() > 0 && mins > 0 && mins < s.getMinHoursPerWeek() * 60) {
                out.add(Violation.of("R4_MIN_HOURS", Severity.WARNING,
                        String.format("%s: %.1fh below min %.0fh", s.getName(), mins / 60.0, (double) s.getMinHoursPerWeek()),
                        s.getId(), null, s.getName(), java.util.Map.of("hours", mins / 60.0, "limit", s.getMinHoursPerWeek())));
            }
        }



        // R7 — senior cover (ADR-0010). Only for templates that have at least one assignment: an empty slot
        // is R5's problem, and reporting both would be noise.
        Map<Long, Boolean> hasSenior = new HashMap<>();
        for (Assignment a : assignments) {
            if (a.getStaff().isSenior()) {
                hasSenior.put(a.getTemplate().getId(), true);
            }
        }
        for (ShiftTemplate t : templates) {
            if (!t.isActive()) {
                continue;
            }
            int have = perTemplate.getOrDefault(t.getId(), 0);
            if (have > 0 && !hasSenior.getOrDefault(t.getId(), false)) {
                Map<String, Object> d = new java.util.LinkedHashMap<>();
                d.put("day", t.getDayOfWeek());
                d.put("label", t.getLabel() == null ? "" : t.getLabel());
                d.put("startTime", t.getStartTime().toString());
                d.put("endTime", t.getEndTime().toString());
                d.put("overnight", t.endsNextDay());
                d.put("have", have);
                out.add(Violation.of("R7_NO_SENIOR", Severity.ERROR,
                        String.format("%s %s has %d staffed but no senior", weekday(t.getDayOfWeek()), label(t), have),
                        null, t.getId(), null, d));
            }
        }

        // R5
        for (ShiftTemplate t : templates) {
            int need = t.getHeadcount();
            int have = perTemplate.getOrDefault(t.getId(), 0);
            if (have < need || have > need) {
                Map<String, Object> d = new java.util.LinkedHashMap<>();
                d.put("day", t.getDayOfWeek());
                d.put("label", t.getLabel() == null ? "" : t.getLabel());
                d.put("startTime", t.getStartTime().toString());
                d.put("endTime", t.getEndTime().toString());
                d.put("overnight", t.endsNextDay());
                d.put("need", need);
                d.put("have", have);
                String prose = String.format("%s %s needs %d, has %d", weekday(t.getDayOfWeek()), label(t), need, have);
                out.add(Violation.of(have < need ? "R5_UNDERSTAFFED" : "R5_OVERSTAFFED",
                        have < need ? Severity.ERROR : Severity.WARNING, prose, null, t.getId(), null, d));
            }
        }
        return out;
    }

    /** Gap in minutes from the END of {@code earlier} to the START of {@code later}; negative if they overlap. */
    public static long restMinutes(Assignment earlier, Assignment later) {
        ShiftTemplate te = earlier.getTemplate(), tl = later.getTemplate();
        var eEnd = te.endDateTime(earlier.getWeekStart());
        var lStart = tl.startDateTime(later.getWeekStart());
        return java.time.Duration.between(eEnd, lStart).toMinutes();
    }

    /**
     * R6. For each staff member, sort shifts by start time and check each consecutive pair. Non-consecutive
     * pairs are always further apart than the consecutive ones *unless shifts overlap* — and an overlap is
     * itself a negative gap on the consecutive pair, so it is reported there.
     */
    public static List<Violation> restViolations(List<Assignment> assignments) {
        List<Violation> out = new ArrayList<>();
        Map<Long, List<Assignment>> byStaff = new HashMap<>();
        for (Assignment a : assignments) {
            byStaff.computeIfAbsent(a.getStaff().getId(), k -> new ArrayList<>()).add(a);
        }
        for (List<Assignment> list : byStaff.values()) {
            list.sort(java.util.Comparator.comparing(a -> a.getTemplate().startDateTime(a.getWeekStart())));
            for (int i = 1; i < list.size(); i++) {
                Assignment prev = list.get(i - 1), next = list.get(i);
                long gap = restMinutes(prev, next);
                String who = next.getStaff().getName();
                if (gap < REST_WARN_HOURS * 60L) {
                    Map<String, Object> d = new java.util.LinkedHashMap<>();
                    d.put("fromDay", prev.getTemplate().getDayOfWeek());
                    d.put("fromTime", prev.getTemplate().getStartTime().toString());
                    d.put("toDay", next.getTemplate().getDayOfWeek());
                    d.put("toTime", next.getTemplate().getStartTime().toString());
                    d.put("gapMinutes", gap);
                    boolean hard = gap < REST_ERROR_HOURS * 60L;
                    String prose = String.format("%s: only %s between %s %s and %s %s", who, fmtGap(gap),
                            weekday(prev.getTemplate().getDayOfWeek()), prev.getTemplate().getStartTime(),
                            weekday(next.getTemplate().getDayOfWeek()), next.getTemplate().getStartTime());
                    out.add(Violation.of(hard ? "R6_REST" : "R6_REST_SHORT", hard ? Severity.ERROR : Severity.WARNING,
                            prose, next.getStaff().getId(), next.getTemplate().getId(), who, d));
                }
            }
        }
        return out;
    }

    private static String fmtGap(long minutes) {
        if (minutes < 0) return "overlapping shifts";
        return String.format("%dh%02dm", minutes / 60, minutes % 60);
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
