package dev.junhub.base.shift;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface DayNoteRepository extends JpaRepository<DayNote, LocalDate> {

    /** Every note in [from, to] inclusive — one query per week view / scheduler call. */
    List<DayNote> findByDayBetweenOrderByDay(LocalDate from, LocalDate to);

    List<DayNote> findAllByOrderByDay();
}
