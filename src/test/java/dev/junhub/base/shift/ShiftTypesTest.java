package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0016, fixed crews: a staff member restricted to certain labels never lands on another label,
 * an empty restriction means any shift, and a template without a label is open to everyone.
 */
class ShiftTypesTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 7);

    private static Staff staff(long id, String name, String... labels) {
        Staff s = new Staff();
        s.setId(id);
        s.setName(name);
        s.setMaxHoursPerWeek(40);
        s.setMinHoursPerWeek(0);
        s.setAvailability(new ArrayList<>(List.of(true, true, true, true, true, true, true)));
        s.setRole(StaffRole.SENIOR);
        s.setShiftTypes(new ArrayList<>(List.of(labels)));
        return s;
    }

    private static ShiftTemplate template(long id, int dow, String start, String end, int headcount, String label) {
        ShiftTemplate t = new ShiftTemplate();
        t.setId(id);
        t.setDayOfWeek(dow);
        t.setStartTime(LocalTime.parse(start));
        t.setEndTime(LocalTime.parse(end));
        t.setHeadcount(headcount);
        t.setLabel(label);
        return t;
    }

    @Test
    void worksLabel_emptyListMeansAnyShift() {
        assertThat(staff(1, "A").worksLabel("opening")).isTrue();
        assertThat(staff(1, "A").worksLabel(null)).isTrue();
        assertThat(staff(1, "A").worksLabel("")).isTrue();
    }

    @Test
    void worksLabel_restrictedToSomeLabels() {
        Staff opener = staff(1, "A", "opening", "middle");
        assertThat(opener.worksLabel("opening")).isTrue();
        assertThat(opener.worksLabel("middle")).isTrue();
        assertThat(opener.worksLabel("late")).isFalse();
        // an unlabelled template is open to everyone, restriction or not
        assertThat(opener.worksLabel(null)).isTrue();
        assertThat(opener.worksLabel("   ")).isTrue();
    }

    @Test
    void scheduler_neverPutsAnOpenerOnALateShift() {
        // Two people: A only openings, B only lates. One opening and one late each day, 1 headcount.
        var staff = List.of(staff(1, "A", "opening"), staff(2, "B", "late"));
        var templates = new ArrayList<ShiftTemplate>();
        for (int d = 0; d < 5; d++) {
            templates.add(template(10 + d, d, "10:20", "18:00", 1, "opening"));
            templates.add(template(20 + d, d, "18:00", "02:00", 1, "late"));
        }

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(3));

        assertThat(r.unfilledSlots()).isEmpty();
        for (Assignment a : r.assignments()) {
            String label = a.getTemplate().getLabel();
            if (a.getStaff().getName().equals("A")) {
                assertThat(label).isEqualTo("opening");
            } else {
                assertThat(label).isEqualTo("late");
            }
        }
    }

    @Test
    void scheduler_reportsUnfilledWhenNobodyWorksThatLabel() {
        // Both people are opening-only, but a late shift is required: it must be reported, not filled.
        var staff = List.of(staff(1, "A", "opening"), staff(2, "B", "opening"));
        var templates = List.of(template(10, 0, "18:00", "02:00", 1, "late"));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.assignments()).isEmpty();
        assertThat(r.unfilledSlots()).hasSize(1);
    }

    @Test
    void scheduler_unlabelledTemplateIsOpenToRestrictedStaff() {
        var staff = List.of(staff(1, "A", "opening"));
        var templates = List.of(template(10, 0, "09:00", "17:00", 1, null));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.unfilledSlots()).isEmpty();
    }
}
