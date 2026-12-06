package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ADR-0013: the month grid is built from the Mondays whose weeks intersect the month. */
class MonthViewTest {

    private static List<String> iso(List<LocalDate> l) { return l.stream().map(LocalDate::toString).toList(); }

    @Test
    void december2026_startsOnNov30_andNeedsFiveWeeks() {
        assertThat(iso(ShiftService.mondaysCovering(YearMonth.of(2026, 12))))
                .containsExactly("2026-11-30", "2026-12-07", "2026-12-14", "2026-12-21", "2026-12-28");
    }

    @Test
    void february2026_startsOnSunday_soTheGridOpensOnJan26() {
        // Feb 1 2026 is a Sunday. To draw Feb 1 the grid must open on its Monday, Jan 26 → five rows, not four.
        // (I first wrote "four weeks" here and the test caught it — the grid covers dates, not just Mondays in the month.)
        assertThat(iso(ShiftService.mondaysCovering(YearMonth.of(2026, 2))))
                .containsExactly("2026-01-26", "2026-02-02", "2026-02-09", "2026-02-16", "2026-02-23");
    }

    @Test
    void aMonthThatStartsOnMondayAndHasThirtyOneDays_needsSixWeeks() {
        // August 2026 starts on a Saturday: first Monday Jul 27 → 27, 3, 10, 17, 24, 31 = six rows.
        assertThat(ShiftService.mondaysCovering(YearMonth.of(2026, 8))).hasSize(6);
        assertThat(ShiftService.mondaysCovering(YearMonth.of(2026, 8)).get(0)).isEqualTo(LocalDate.of(2026, 7, 27));
    }

    @Test
    void everyReturnedDateIsAMondayAndTheLastOneIsInsideTheMonth() {
        for (YearMonth ym : List.of(YearMonth.of(2026, 1), YearMonth.of(2026, 12), YearMonth.of(2027, 2), YearMonth.of(2028, 2))) {
            List<LocalDate> weeks = ShiftService.mondaysCovering(ym);
            assertThat(weeks).allMatch(d -> d.getDayOfWeek().getValue() == 1);
            assertThat(weeks.get(weeks.size() - 1)).isBeforeOrEqualTo(ym.atEndOfMonth());
            assertThat(weeks.get(0)).isBeforeOrEqualTo(ym.atDay(1));
            // the grid must cover the whole month
            assertThat(weeks.get(0)).isBeforeOrEqualTo(ym.atDay(1));
            assertThat(weeks.get(weeks.size() - 1).plusDays(6)).isAfterOrEqualTo(ym.atEndOfMonth());
        }
    }
}
