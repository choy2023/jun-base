package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RuleValidatorTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 7);

    private static Staff staff(long id, String name, int max, int min, boolean... av) {
        Staff s = new Staff();
        s.setId(id);
        s.setName(name);
        s.setMaxHoursPerWeek(max);
        s.setMinHoursPerWeek(min);
        List<Boolean> a = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            a.add(i < av.length ? av[i] : true);
        }
        s.setAvailability(a);
        s.setRole(StaffRole.SENIOR); // R7 (ADR-0010) is covered in SeniorCoverTest; here everyone qualifies
        return s;
    }

    private static ShiftTemplate template(long id, int dow, String start, String end, int headcount) {
        ShiftTemplate t = new ShiftTemplate();
        t.setId(id);
        t.setDayOfWeek(dow);
        t.setStartTime(LocalTime.parse(start));
        t.setEndTime(LocalTime.parse(end));
        t.setHeadcount(headcount);
        return t;
    }

    private static Assignment assign(Staff s, ShiftTemplate t) {
        Assignment a = new Assignment();
        a.setWeekStart(MON);
        a.setStaff(s);
        a.setTemplate(t);
        return a;
    }

    private static List<String> codes(List<RuleValidator.Violation> v) {
        return v.stream().map(RuleValidator.Violation::code).toList();
    }

    @Test
    void cleanWeekHasNoViolations() {
        Staff a = staff(1, "A", 40, 0);
        ShiftTemplate t = template(10, 0, "09:00", "17:00", 1);
        Map<Long, Staff> byId = Map.of(1L, a);

        var v = RuleValidator.validate(MON, List.of(t), List.of(assign(a, t)), byId);

        assertThat(v).isEmpty();
    }

    @Test
    void flagsAvailabilityBreach() {
        Staff a = staff(1, "A", 40, 0, false); // Monday off
        ShiftTemplate t = template(10, 0, "09:00", "17:00", 1);

        var v = RuleValidator.validate(MON, List.of(t), List.of(assign(a, t)), Map.of(1L, a));

        assertThat(codes(v)).contains("R1_AVAILABILITY");
    }

    @Test
    void flagsDoubleBookingSameDay() {
        Staff a = staff(1, "A", 40, 0);
        ShiftTemplate am = template(10, 0, "09:00", "12:00", 1);
        ShiftTemplate pm = template(11, 0, "13:00", "17:00", 1);

        var v = RuleValidator.validate(MON, List.of(am, pm), List.of(assign(a, am), assign(a, pm)), Map.of(1L, a));

        assertThat(codes(v)).contains("R2_DOUBLE_DAY");
    }

    @Test
    void flagsOverMaxHours() {
        Staff a = staff(1, "A", 8, 0); // max 8h
        ShiftTemplate d1 = template(10, 0, "09:00", "17:00", 1);
        ShiftTemplate d2 = template(11, 1, "09:00", "17:00", 1);

        var v = RuleValidator.validate(MON, List.of(d1, d2), List.of(assign(a, d1), assign(a, d2)), Map.of(1L, a));

        assertThat(codes(v)).contains("R3_MAX_HOURS");
    }

    @Test
    void warnsOnUnderMinHours_onlyIfTheyWorkedSomething() {
        Staff a = staff(1, "A", 40, 16); // min 16h
        Staff idle = staff(2, "Idle", 40, 16);
        ShiftTemplate t = template(10, 0, "09:00", "12:00", 1); // 3h

        var v = RuleValidator.validate(MON, List.of(t), List.of(assign(a, t)),
                Map.of(1L, a, 2L, idle));

        assertThat(codes(v)).contains("R4_MIN_HOURS");
        assertThat(v.stream().filter(x -> x.code().equals("R4_MIN_HOURS")).map(RuleValidator.Violation::staffId))
                .containsExactly(1L); // idle staff is not warned (0h is a different signal than "under minimum")
    }

    @Test
    void flagsUnderAndOverStaffing() {
        Staff a = staff(1, "A", 40, 0);
        ShiftTemplate needs2 = template(10, 0, "09:00", "17:00", 2);
        ShiftTemplate needs1 = template(11, 1, "09:00", "17:00", 1);

        var v = RuleValidator.validate(MON, List.of(needs2, needs1),
                List.of(assign(a, needs1), assign(a, needs1)), Map.of(1L, a));

        assertThat(codes(v)).contains("R5_UNDERSTAFFED"); // needs2 has 0
        assertThat(codes(v)).contains("R5_OVERSTAFFED");  // needs1 has 2
    }

    @Test
    void severityLevels_areConsistent() {
        Staff a = staff(1, "A", 40, 16);
        ShiftTemplate t = template(10, 0, "09:00", "12:00", 1);
        var v = RuleValidator.validate(MON, List.of(t), List.of(assign(a, t)), Map.of(1L, a));
        assertThat(v).allSatisfy(x -> assertThat(x.severity()).isEqualTo(RuleValidator.Severity.WARNING));
    }
}
