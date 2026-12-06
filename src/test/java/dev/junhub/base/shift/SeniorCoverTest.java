package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0010: roles are an enum and every staffed shift needs a senior on it (R7).
 * The incident this prevents: two juniors (or a junior and a trial) closing the shop alone.
 */
class SeniorCoverTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 7);

    private static long tplSeq = 1;

    private static ShiftTemplate tpl(int dow, String start, String end, int head) {
        ShiftTemplate t = new ShiftTemplate();
        t.setId(tplSeq++); // the scheduler keys per-template state (senior cover, fill count) by id
        t.setDayOfWeek(dow);
        t.setStartTime(LocalTime.parse(start));
        t.setEndTime(LocalTime.parse(end));
        t.setHeadcount(head);
        t.setActive(true);
        return t;
    }

    private static Staff staff(long id, String name, StaffRole role, int... days) {
        Staff s = new Staff();
        s.setId(id);
        s.setName(name);
        s.setMaxHoursPerWeek(80);
        s.setMinHoursPerWeek(0);
        s.setRole(role);
        List<Boolean> avail = new ArrayList<>(List.of(false, false, false, false, false, false, false));
        for (int d : days) avail.set(d, true);
        s.setAvailability(avail);
        s.setActive(true);
        return s;
    }

    private static Assignment as(Staff s, ShiftTemplate t) {
        Assignment a = new Assignment();
        a.setWeekStart(MON);
        a.setStaff(s);
        a.setTemplate(t);
        a.setPinned(true);
        return a;
    }

    private static List<RuleValidator.Violation> validate(List<ShiftTemplate> t, List<Assignment> a, Staff... staff) {
        java.util.Map<Long, Staff> byId = new java.util.HashMap<>();
        for (Staff s : staff) byId.put(s.getId(), s);
        return RuleValidator.validate(MON, t, a, byId);
    }

    // ---------------------------------------------------------------- enum

    @Test
    void roleOrderAndSeniorFlag() {
        assertThat(StaffRole.TRIAL.rank()).isLessThan(StaffRole.JUNIOR.rank());
        assertThat(StaffRole.JUNIOR.rank()).isLessThan(StaffRole.SENIOR.rank());
        assertThat(StaffRole.SENIOR.rank()).isLessThan(StaffRole.MANAGER.rank());
        assertThat(StaffRole.TRIAL.countsAsSenior()).isFalse();
        assertThat(StaffRole.JUNIOR.countsAsSenior()).isFalse();
        assertThat(StaffRole.SENIOR.countsAsSenior()).isTrue();
        assertThat(StaffRole.MANAGER.countsAsSenior()).isTrue();
    }

    @Test
    void roleParseIsTolerantOnCaseButRejectsUnknownValues() {
        assertThat(StaffRole.parse("senior")).isEqualTo(StaffRole.SENIOR);
        assertThat(StaffRole.parse(" Manager ")).isEqualTo(StaffRole.MANAGER);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> StaffRole.parse("shift lead"))
                .isInstanceOf(IllegalArgumentException.class); // → 400 via ApiExceptionHandler
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> StaffRole.parse(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void defaultRoleIsJuniorNotTrial() {
        // existing rows (V1 had no role) must not suddenly violate R7 on every past week
        assertThat(new Staff().getRole()).isEqualTo(StaffRole.JUNIOR);
        assertThat(new Staff().isSenior()).isFalse();
    }

    // ---------------------------------------------------------------- R7 validator

    @Test
    void juniorOnlyShiftIsAnError() {
        Staff j1 = staff(1, "J1", StaffRole.JUNIOR, 0), j2 = staff(2, "J2", StaffRole.JUNIOR, 0);
        ShiftTemplate t = tpl(0, "17:00", "22:00", 2);
        List<RuleValidator.Violation> v = validate(List.of(t), List.of(as(j1, t), as(j2, t)), j1, j2);
        assertThat(v).anySatisfy(x -> {
            assertThat(x.code()).isEqualTo("R7_NO_SENIOR");
            assertThat(x.severity()).isEqualTo(RuleValidator.Severity.ERROR);
            assertThat(x.templateId()).isEqualTo(t.getId());
            assertThat(x.detail()).containsEntry("have", 2);
        });
    }

    @Test
    void trialAndJuniorAloneIsAlsoAnError_managerOrSeniorClearsIt() {
        Staff trial = staff(1, "T", StaffRole.TRIAL, 0), j = staff(2, "J", StaffRole.JUNIOR, 0);
        ShiftTemplate t = tpl(0, "17:00", "22:00", 2);
        assertThat(validate(List.of(t), List.of(as(trial, t), as(j, t)), trial, j))
                .anyMatch(x -> x.code().equals("R7_NO_SENIOR"));

        Staff mgr = staff(3, "M", StaffRole.MANAGER, 0);
        assertThat(validate(List.of(t), List.of(as(trial, t), as(mgr, t)), trial, mgr))
                .noneMatch(x -> x.code().equals("R7_NO_SENIOR"));
    }

    @Test
    void emptySlotIsR5sBusinessNotR7() {
        Staff j = staff(1, "J", StaffRole.JUNIOR, 0);
        ShiftTemplate t = tpl(0, "17:00", "22:00", 1);
        List<RuleValidator.Violation> v = validate(List.of(t), List.of(), j);
        assertThat(v).anyMatch(x -> x.code().equals("R5_UNDERSTAFFED"));
        assertThat(v).noneMatch(x -> x.code().equals("R7_NO_SENIOR"));
    }

    // ---------------------------------------------------------------- scheduler

    @Test
    void schedulerPutsASeniorOnTheFirstSlotThenFillsWithLeastHours() {
        Staff j1 = staff(1, "J1", StaffRole.JUNIOR, 0), j2 = staff(2, "J2", StaffRole.JUNIOR, 0);
        Staff s1 = staff(3, "S1", StaffRole.SENIOR, 0), s2 = staff(4, "S2", StaffRole.SENIOR, 0);
        ShiftTemplate need2 = tpl(0, "17:00", "22:00", 2);
        Scheduler.Result r = Scheduler.schedule(MON, List.of(need2), List.of(j1, j2, s1, s2), List.of(), new Random(1));

        assertThat(r.unfilledSlots()).isEmpty();
        assertThat(r.assignments()).hasSize(2);
        // slot 1 is senior-only by construction; slot 2 is open to everyone on equal hours (0h each), so
        // the tie-break may legitimately pick the other senior. The invariant that matters: ≥1 senior, never 0.
        assertThat(r.assignments()).anyMatch(a -> a.getStaff().isSenior());
        long seniors = r.assignments().stream().filter(a -> a.getStaff().isSenior()).count();
        assertThat(seniors).isBetween(1L, 2L);
    }

    @Test
    void schedulerRefusesToFillAWeekWhereNoSeniorIsAvailable() {
        Staff j1 = staff(1, "J1", StaffRole.JUNIOR, 0), j2 = staff(2, "J2", StaffRole.JUNIOR, 0);
        Staff s = staff(3, "S", StaffRole.SENIOR, 1, 2, 3, 4, 5, 6); // senior off on Mondays
        ShiftTemplate mon = tpl(0, "17:00", "22:00", 2);
        Scheduler.Result r = Scheduler.schedule(MON, List.of(mon), List.of(j1, j2, s), List.of(), new Random(1));

        // BOTH slots unfilled — never "one junior, no senior"
        assertThat(r.unfilledSlots()).hasSize(2);
        assertThat(r.assignedCount()).isZero();
        assertThat(r.assignments()).isEmpty();
    }

    @Test
    void schedulerLeavesTheRestEmptyWhenOnlyOneSeniorExistsForATwoSlotTemplate() {
        // one senior, headcount 2, nobody else: the senior goes in, the second slot is reported unfilled
        Staff s = staff(3, "S", StaffRole.SENIOR, 0);
        ShiftTemplate need2 = tpl(0, "17:00", "22:00", 2);
        Scheduler.Result r = Scheduler.schedule(MON, List.of(need2), List.of(s), List.of(), new Random(1));
        assertThat(r.assignments()).hasSize(1);
        assertThat(r.assignments().get(0).getStaff().getName()).isEqualTo("S");
        assertThat(r.unfilledSlots()).hasSize(1);
    }

    @Test
    void pinnedJuniorDoesNotCountAsSeniorCover_andAutoAddsASeniorAlongside() {
        // a manager hand-pinned a junior on the close; auto-fill must put a senior next to them, not another junior
        Staff j1 = staff(1, "J1", StaffRole.JUNIOR, 0), j2 = staff(2, "J2", StaffRole.JUNIOR, 0);
        Staff s = staff(3, "S", StaffRole.SENIOR, 0);
        ShiftTemplate close = tpl(0, "22:00", "02:00", 2);
        Assignment pinnedJunior = as(j1, close);
        Scheduler.Result r = Scheduler.schedule(MON, List.of(close), List.of(j1, j2, s), List.of(pinnedJunior), new Random(1));

        assertThat(r.unfilledSlots()).isEmpty();
        assertThat(r.assignments()).hasSize(2);
        assertThat(r.assignments()).filteredOn(a -> !a.isPinned()).singleElement()
                .satisfies(a -> assertThat(a.getStaff().getName()).isEqualTo("S"));
    }

    @Test
    void seniorSlotIsOrderedMostConstrainedFirst_soAWeekWithManySlotsStillFindsASenior() {
        // two templates both need a senior; one senior can only do one of them (one shift per day) → the
        // template with fewer senior options goes first, the other is reported, not silently filled with juniors
        Staff j = staff(1, "J", StaffRole.JUNIOR, 0);
        Staff sMon = staff(2, "S-mon", StaffRole.SENIOR, 0);   // available Monday only
        ShiftTemplate monEarly = tpl(0, "09:00", "13:00", 1);
        ShiftTemplate monLate = tpl(0, "17:00", "22:00", 1);
        Scheduler.Result r = Scheduler.schedule(MON, List.of(monEarly, monLate), List.of(j, sMon), List.of(), new Random(1));

        assertThat(r.assignments()).hasSize(1);
        assertThat(r.assignments().get(0).getStaff().getName()).isEqualTo("S-mon");
        assertThat(r.unfilledSlots()).hasSize(1);
        assertThat(r.unfilledSlots().get(0).getDayOfWeek()).isEqualTo(0);
    }
}
