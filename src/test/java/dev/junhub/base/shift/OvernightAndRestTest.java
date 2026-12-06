package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0009: overnight shifts (end <= start → next day) and R6 minimum rest.
 * Scenario taken from the user's shop: open 10:20, close 22:00 or 02:00.
 */
class OvernightAndRestTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 7); // Monday

    private static ShiftTemplate tpl(int dow, String start, String end, int head) {
        ShiftTemplate t = new ShiftTemplate();
        t.setDayOfWeek(dow);
        t.setStartTime(LocalTime.parse(start));
        t.setEndTime(LocalTime.parse(end));
        t.setHeadcount(head);
        t.setActive(true);
        return t;
    }

    private static Staff staff(long id, String name, int... days) {
        Staff s = new Staff();
        s.setId(id);
        s.setName(name);
        s.setMaxHoursPerWeek(80);
        s.setMinHoursPerWeek(0);
        List<Boolean> avail = new ArrayList<>(List.of(false, false, false, false, false, false, false));
        for (int d : days) avail.set(d, true);
        s.setAvailability(avail);
        s.setActive(true);
        s.setRole(StaffRole.SENIOR); // R7 (ADR-0010) is tested in SeniorCoverTest; here everyone qualifies
        return s;
    }

    private static Assignment as(Staff s, ShiftTemplate t, LocalDate week) {
        Assignment a = new Assignment();
        a.setWeekStart(week);
        a.setStaff(s);
        a.setTemplate(t);
        a.setPinned(true);
        return a;
    }

    // ---------------------------------------------------------------- encoding

    @Test
    void overnightMinutesCountTheHoursPastMidnight() {
        assertThat(tpl(0, "22:00", "02:00", 1).minutes()).isEqualTo(240);
        assertThat(tpl(0, "17:00", "01:30", 1).minutes()).isEqualTo(510);
        assertThat(tpl(0, "10:20", "22:00", 1).minutes()).isEqualTo(700); // 11h40m
        assertThat(tpl(0, "10:00", "10:00", 1).minutes()).isEqualTo(24 * 60); // equal = 24h per ADR
        assertThat(tpl(0, "22:00", "02:00", 1).endsNextDay()).isTrue();
        assertThat(tpl(0, "09:00", "17:00", 1).endsNextDay()).isFalse();
    }

    @Test
    void endDateTimeRollsToNextCalendarDayOnlyForOvernight() {
        ShiftTemplate close = tpl(4, "22:00", "02:00", 1); // Friday
        assertThat(close.startDateTime(MON)).isEqualTo(MON.plusDays(4).atTime(22, 0));
        assertThat(close.endDateTime(MON)).isEqualTo(MON.plusDays(5).atTime(2, 0)); // Saturday 02:00

        ShiftTemplate day = tpl(0, "10:20", "22:00", 1);
        assertThat(day.endDateTime(MON)).isEqualTo(MON.atTime(22, 0));
    }

    // ---------------------------------------------------------------- R6 validator

    @Test
    void closeAtTwoThenOpenAtTenTwentyIsARestError() {
        // the exact pattern the user described: 02:00 finish → 10:20 start = 8h20m
        Staff s = staff(1, "JUN", 0, 1);
        ShiftTemplate sunClose = tpl(6, "22:00", "02:00", 1);   // Sunday → ends Monday 02:00
        ShiftTemplate monOpen = tpl(0, "10:20", "22:00", 1);
        List<Assignment> rows = List.of(as(s, sunClose, MON.minusWeeks(1)), as(s, monOpen, MON));

        List<RuleValidator.Violation> v = RuleValidator.validate(MON, List.of(sunClose, monOpen), rows, java.util.Map.of(1L, s));

        assertThat(v).anySatisfy(x -> {
            assertThat(x.code()).isEqualTo("R6_REST");
            assertThat(x.severity()).isEqualTo(RuleValidator.Severity.ERROR);
            assertThat(x.message()).contains("JUN").contains("8h20m");
        });
        // ...and the previous week's row must NOT be counted as this week's hours / double-day
        assertThat(v).noneMatch(x -> x.code().equals("R3_MAX_HOURS") || x.code().equals("R2_DOUBLE_DAY") || x.code().equals("R1_AVAILABILITY"));
    }

    @Test
    void closeAtTenThenOpenAtTenTwentyIsOnlyAShortRestWarning() {
        // 22:00 finish → 10:20 start = 12h20m ≥ 12h → fine. 22:00 → 09:00 = 11h → warning.
        Staff s = staff(1, "JUN", 0, 1);
        ShiftTemplate sunClose = tpl(6, "22:00", "01:30", 1);   // ends Mon 01:30 → gap to 10:20 is 8h50m → error
        List<Assignment> err = List.of(as(s, sunClose, MON.minusWeeks(1)), as(s, tpl(0, "10:20", "22:00", 1), MON));
        assertThat(RuleValidator.validate(MON, List.of(), err, java.util.Map.of(1L, s)))
                .anyMatch(x -> x.code().equals("R6_REST"));

        ShiftTemplate sunClose10 = tpl(6, "14:00", "22:00", 1); // ends Sun 22:00 → gap to Mon 09:00 = 11h → warning
        List<Assignment> warn = List.of(as(s, sunClose10, MON.minusWeeks(1)), as(s, tpl(0, "09:00", "17:00", 1), MON));
        List<RuleValidator.Violation> vw = RuleValidator.validate(MON, List.of(), warn, java.util.Map.of(1L, s));
        assertThat(vw).anyMatch(x -> x.code().equals("R6_REST_SHORT") && x.severity() == RuleValidator.Severity.WARNING);
        assertThat(vw).noneMatch(x -> x.code().equals("R6_REST"));

        ShiftTemplate sunClose10b = tpl(6, "14:00", "22:00", 1); // → gap to Mon 10:20 = 12h20m → nothing
        List<Assignment> ok = List.of(as(s, sunClose10b, MON.minusWeeks(1)), as(s, tpl(0, "10:20", "22:00", 1), MON));
        assertThat(RuleValidator.validate(MON, List.of(), ok, java.util.Map.of(1L, s))).noneMatch(x -> x.code().startsWith("R6"));
    }

    @Test
    void restIsMeasuredAcrossTheWholeWeekNotJustAdjacentDays() {
        // a 22:00–06:00 (8h overnight) followed by a 12:00 start the next day is only 6h rest → error
        Staff s = staff(1, "JUN", 0, 1);
        List<Assignment> rows = List.of(as(s, tpl(0, "22:00", "06:00", 1), MON), as(s, tpl(1, "12:00", "20:00", 1), MON));
        assertThat(RuleValidator.validate(MON, List.of(), rows, java.util.Map.of(1L, s)))
                .anyMatch(x -> x.code().equals("R6_REST") && x.message().contains("6h00m"));
    }

    @Test
    void overlappingShiftsForOnePersonAreReportedAsRestError() {
        Staff s = staff(1, "JUN", 0, 1);
        List<Assignment> rows = List.of(as(s, tpl(0, "10:00", "18:00", 1), MON), as(s, tpl(0, "16:00", "22:00", 1), MON));
        List<RuleValidator.Violation> v = RuleValidator.validate(MON, List.of(), rows, java.util.Map.of(1L, s));
        assertThat(v).anyMatch(x -> x.code().equals("R6_REST") && x.message().contains("overlapping"));
        assertThat(v).anyMatch(x -> x.code().equals("R2_DOUBLE_DAY")); // and still flagged by R2
    }

    // ---------------------------------------------------------------- scheduler honours R6

    @Test
    void schedulerNeverCreatesARestErrorAndPrefersTheRestedPerson() {
        Staff jun = staff(1, "JUN", 0, 1, 6);
        Staff cleo = staff(2, "Cleo", 0, 1, 6);
        ShiftTemplate sunClose = tpl(6, "22:00", "02:00", 1);   // ends Mon 02:00
        ShiftTemplate monOpen = tpl(0, "10:20", "22:00", 1);    // Mon 10:20 — only 8h20m after a close

        // JUN is pinned on Sunday's close (previous week), so JUN cannot take Monday's open.
        List<Assignment> existing = List.of(as(jun, sunClose, MON.minusWeeks(1)));
        Scheduler.Result r = Scheduler.schedule(MON, List.of(monOpen), List.of(jun, cleo), existing, new java.util.Random(1));

        assertThat(r.unfilledSlots()).isEmpty();
        assertThat(r.assignments()).singleElement().satisfies(a -> {
            assertThat(a.getStaff().getName()).isEqualTo("Cleo");
            assertThat(a.getWeekStart()).isEqualTo(MON);
        });
    }

    @Test
    void schedulerLeavesASlotUnfilledRatherThanBreakingRest() {
        Staff jun = staff(1, "JUN", 0, 1);
        ShiftTemplate sunClose = tpl(6, "22:00", "02:00", 1);
        ShiftTemplate monOpen = tpl(0, "10:20", "22:00", 1);
        List<Assignment> existing = List.of(as(jun, sunClose, MON.minusWeeks(1)));
        Scheduler.Result r = Scheduler.schedule(MON, List.of(monOpen), List.of(jun), existing, new java.util.Random(1));
        assertThat(r.assignedCount()).isZero();
        assertThat(r.unfilledSlots()).containsExactly(monOpen);
    }

    @Test
    void schedulerSplitsTwoSlotsBetweenTwoPeopleUsingOvernightMinutes() {
        // 4h overnight + 8h day, two people → one each; the 8h (longest) goes first, the other person gets the close.
        Staff a = staff(1, "A", 0, 1);
        Staff b = staff(2, "B", 0, 1);
        ShiftTemplate close = tpl(0, "22:00", "02:00", 1);    // 4h, Mon night
        ShiftTemplate day = tpl(1, "09:00", "17:00", 1);      // 8h, Tue — 31h after Wed 02:00
        Scheduler.Result r = Scheduler.schedule(MON, List.of(close, day), List.of(a, b), List.of(), new java.util.Random(1));
        assertThat(r.assignments()).hasSize(2);
        assertThat(r.assignments()).extracting(x -> x.getStaff().getName()).doesNotHaveDuplicates();
        // and the overnight shift counts as 240 real minutes for the week
        int total = r.assignments().stream().mapToInt(x -> x.getTemplate().minutes()).sum();
        assertThat(total).isEqualTo(240 + 480);
    }

    @Test
    void previousWeekRowsDoNotLeakIntoThisWeeksMinutesOrDoubleDay() {
        Staff s = staff(1, "JUN", 0, 1);
        // last week Monday + this week Monday — two shifts on a Monday but in different weeks: not R2
        List<Assignment> rows = List.of(as(s, tpl(0, "09:00", "17:00", 1), MON.minusWeeks(1)), as(s, tpl(0, "17:00", "22:00", 1), MON));
        List<RuleValidator.Violation> v = RuleValidator.validate(MON, List.of(), rows, java.util.Map.of(1L, s));
        assertThat(v).noneMatch(x -> x.code().equals("R2_DOUBLE_DAY"));
        assertThat(v).noneMatch(x -> x.code().equals("R3_MAX_HOURS"));
    }
}
