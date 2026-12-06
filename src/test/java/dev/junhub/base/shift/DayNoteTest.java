package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0011: a CLOSED date removes that weekday's templates from the week; a NOTE leaves them alone.
 * effectiveTemplates() is the single seam — R5 and the scheduler both consume it, so they can never disagree.
 */
class DayNoteTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 21); // Mon 21 → Fri 25 = Christmas Day

    private static long seq = 1;

    private static ShiftTemplate tpl(int dow, int head) {
        ShiftTemplate t = new ShiftTemplate();
        t.setId(seq++);
        t.setDayOfWeek(dow);
        t.setStartTime(LocalTime.parse("17:00"));
        t.setEndTime(LocalTime.parse("22:00"));
        t.setHeadcount(head);
        t.setActive(true);
        return t;
    }

    private static Staff senior(long id, String name) {
        Staff s = new Staff();
        s.setId(id);
        s.setName(name);
        s.setMaxHoursPerWeek(80);
        s.setMinHoursPerWeek(0);
        s.setRole(StaffRole.SENIOR);
        s.setAvailability(new ArrayList<>(List.of(true, true, true, true, true, true, true)));
        s.setActive(true);
        return s;
    }

    @Test
    void closedDateRemovesThatWeekdaysTemplatesOnly() {
        List<ShiftTemplate> all = List.of(tpl(0, 1), tpl(1, 1), tpl(4, 2), tpl(4, 1)); // Mon, Tue, Fri ×2
        List<ShiftTemplate> eff = ShiftService.effectiveTemplates(all, MON, Set.of(LocalDate.of(2026, 12, 25))); // Fri
        assertThat(eff).extracting(ShiftTemplate::getDayOfWeek).containsExactly(0, 1);
    }

    @Test
    void noClosedDatesMeansNoChange() {
        List<ShiftTemplate> all = List.of(tpl(0, 1), tpl(4, 2));
        assertThat(ShiftService.effectiveTemplates(all, MON, Set.of())).isSameAs(all);
        // a CLOSED date in a different week does not touch this week's templates — the function scopes by weekStart itself
        assertThat(ShiftService.effectiveTemplates(all, MON, Set.of(LocalDate.of(2026, 12, 18)))).isEqualTo(all); // Fri, previous week
        assertThat(ShiftService.effectiveTemplates(all, MON, Set.of(LocalDate.of(2027, 1, 1)))).isEqualTo(all); // Fri next year
    }

    @Test
    void schedulerGivenEffectiveTemplatesNeverPlacesAnyoneOnTheClosedDay() {
        Staff s = senior(1, "S");
        List<ShiftTemplate> all = List.of(tpl(0, 1), tpl(4, 2));
        List<ShiftTemplate> eff = ShiftService.effectiveTemplates(all, MON, Set.of(LocalDate.of(2026, 12, 25)));
        Scheduler.Result r = Scheduler.schedule(MON, eff, List.of(s), List.of(), new Random(1));
        assertThat(r.unfilledSlots()).isEmpty();
        assertThat(r.assignments()).hasSize(1).allMatch(a -> a.getTemplate().getDayOfWeek() == 0);
    }

    @Test
    void validatorSeesNoUnderstaffingOnAClosedDay() {
        // with the raw template list Friday would be "needs 2, has 0"; with the effective list it is simply absent
        Staff s = senior(1, "S");
        ShiftTemplate mon = tpl(0, 1);
        ShiftTemplate fri = tpl(4, 2);
        List<ShiftTemplate> eff = ShiftService.effectiveTemplates(List.of(mon, fri), MON, Set.of(LocalDate.of(2026, 12, 25)));
        List<RuleValidator.Violation> v = RuleValidator.validate(MON, eff, List.of(), java.util.Map.of(1L, s));
        assertThat(v).noneMatch(x -> x.code().startsWith("R5") && x.detail() != null && Integer.valueOf(4).equals(x.detail().get("day")));
        assertThat(v).anyMatch(x -> x.code().equals("R5_UNDERSTAFFED") && Integer.valueOf(0).equals(x.detail().get("day")));
    }

    @Test
    void closedDayCountsTowardRequiredSlotsExactly() {
        // required = sum of effective headcounts → Fri (2) dropped, so 1 (Mon) + 0 (Fri) = 1
        List<ShiftTemplate> eff = ShiftService.effectiveTemplates(List.of(tpl(0, 1), tpl(4, 2)), MON, Set.of(LocalDate.of(2026, 12, 25)));
        assertThat(eff.stream().mapToInt(ShiftTemplate::getHeadcount).sum()).isEqualTo(1);
    }
}
