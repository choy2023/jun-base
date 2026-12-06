package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The scheduler is a pure function, so these tests are the executable specification of the algorithm (ADR-004).
 * Each test names the property it protects; if a refactor breaks one, the name tells you which guarantee died.
 */
class SchedulerTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 7); // a Monday

    private static Staff staff(long id, String name, int maxHours, int minHours, boolean... availability) {
        Staff s = new Staff();
        s.setId(id);
        s.setName(name);
        s.setMaxHoursPerWeek(maxHours);
        s.setMinHoursPerWeek(minHours);
        List<Boolean> av = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            av.add(i < availability.length ? availability[i] : true);
        }
        s.setAvailability(av);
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

    @Test
    void fillsEverySlotWhenEveryoneIsAvailable() {
        var staff = List.of(staff(1, "A", 40, 0), staff(2, "B", 40, 0), staff(3, "C", 40, 0));
        var templates = List.of(
                template(10, 0, "09:00", "17:00", 2),
                template(11, 1, "09:00", "17:00", 2));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.unfilledSlots()).isEmpty();
        assertThat(r.assignments()).hasSize(4);
    }

    @Test
    void respectsAvailability_weekdayOff() {
        // A cannot work Monday; Monday needs 1 → must be B
        var staff = List.of(staff(1, "A", 40, 0, false, true), staff(2, "B", 40, 0));
        var templates = List.of(template(10, 0, "09:00", "17:00", 1));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.assignments()).hasSize(1);
        assertThat(r.assignments().get(0).getStaff().getName()).isEqualTo("B");
    }

    @Test
    void respectsMaxHours_reportsUnfilledInsteadOfExceeding() {
        // 8h shift, A max 7h → nobody fits
        var staff = List.of(staff(1, "A", 7, 0));
        var templates = List.of(template(10, 0, "09:00", "17:00", 1));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.assignments()).isEmpty();
        assertThat(r.unfilledSlots()).hasSize(1);
    }

    @Test
    void oneShiftPerDay_neverDoubleBooks() {
        // two templates on Monday, one person → only one filled
        var staff = List.of(staff(1, "A", 40, 0));
        var templates = List.of(
                template(10, 0, "09:00", "12:00", 1),
                template(11, 0, "13:00", "17:00", 1));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.assignments()).hasSize(1);
        assertThat(r.unfilledSlots()).hasSize(1);
    }

    @Test
    void fairness_spreadsHoursAcrossStaff() {
        // 5 shifts of 8h, 2 people (40h max each) → 3/2 split, never 5/0
        var staff = List.of(staff(1, "A", 40, 0), staff(2, "B", 40, 0));
        List<ShiftTemplate> templates = new ArrayList<>();
        for (int d = 0; d < 5; d++) {
            templates.add(template(10 + d, d, "09:00", "17:00", 1));
        }

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(7));

        var perStaff = RuleValidator.minutesPerStaff(r.assignments());
        assertThat(perStaff.get(1L)).isEqualTo(3 * 480);
        assertThat(perStaff.get(2L)).isEqualTo(2 * 480);
    }

    @Test
    void prefersStaffStillUnderTheirMinimum_whenHoursAreTied() {
        // A and B both start at 0h; A has min 16h, B has none. The first slot goes to A (tie on hours → min-hours gap decides).
        var staff = List.of(staff(1, "A", 40, 16), staff(2, "B", 40, 0));
        var templates = List.of(template(10, 0, "09:00", "17:00", 1));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.assignments()).hasSize(1);
        assertThat(r.assignments().get(0).getStaff().getName()).isEqualTo("A");
    }

    @Test
    void minHoursDoesNotOverrideFairnessOnceAIsAhead() {
        // After A has 8h and B has 0h, the next slot goes to B even though A is still under their minimum:
        // "least hours first" wins, the min-hours gap only breaks ties. Prevents dumping everything on one person.
        var staff = List.of(staff(1, "A", 40, 16), staff(2, "B", 40, 0));
        var templates = List.of(
                template(10, 0, "09:00", "17:00", 1),
                template(11, 1, "09:00", "17:00", 1));

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        var perStaff = RuleValidator.minutesPerStaff(r.assignments());
        assertThat(perStaff.get(1L)).isEqualTo(480);
        assertThat(perStaff.get(2L)).isEqualTo(480);
    }

    @Test
    void pinnedAssignmentsSurviveAndConstrainTheRest() {
        // A is pinned on Monday; Monday needs 2 → B must take the second slot, not A twice
        Staff a = staff(1, "A", 40, 0);
        Staff b = staff(2, "B", 40, 0);
        ShiftTemplate t = template(10, 0, "09:00", "17:00", 2);
        Assignment pin = new Assignment();
        pin.setWeekStart(MON);
        pin.setStaff(a);
        pin.setTemplate(t);
        pin.setPinned(true);

        Scheduler.Result r = Scheduler.schedule(MON, List.of(t), List.of(a, b), List.of(pin), new Random(1));

        assertThat(r.assignments()).hasSize(2);
        assertThat(r.assignments()).filteredOn(Assignment::isPinned).hasSize(1);
        assertThat(r.assignments()).extracting(x -> x.getStaff().getName()).containsExactlyInAnyOrder("A", "B");
    }

    @Test
    void mostConstrainedSlotFirst_makesOtherwiseInfeasibleWeekFeasible() {
        // Classic greedy trap: if the "popular" shift is filled first, the only person who can do the rare shift is taken.
        // A: available Mon+Tue. B: Mon only. Tue needs 1, Mon needs 1.
        // Filling Mon first with A would leave Tue unfillable (B can't do Tue). Filling Tue first (fewer eligible) works.
        var staff = List.of(staff(1, "A", 40, 0, true, true), staff(2, "B", 40, 0, true, false));
        var templates = List.of(
                template(10, 0, "09:00", "17:00", 1),  // Mon
                template(11, 1, "09:00", "17:00", 1)); // Tue

        Scheduler.Result r = Scheduler.schedule(MON, templates, staff, List.of(), new Random(1));

        assertThat(r.unfilledSlots()).isEmpty();
        var tue = r.assignments().stream().filter(x -> x.getTemplate().getDayOfWeek() == 1).findFirst().orElseThrow();
        assertThat(tue.getStaff().getName()).isEqualTo("A");
    }

    @Test
    void deterministicForSameSeed() {
        var staff = List.of(staff(1, "A", 40, 0), staff(2, "B", 40, 0), staff(3, "C", 40, 0));
        var templates = List.of(template(10, 0, "09:00", "17:00", 3));

        var r1 = Scheduler.schedule(MON, templates, staff, List.of(), new Random(42));
        var r2 = Scheduler.schedule(MON, templates, staff, List.of(), new Random(42));

        assertThat(r1.assignments()).extracting(x -> x.getStaff().getName())
                .isEqualTo(r2.assignments().stream().map(x -> x.getStaff().getName()).toList());
    }
}
