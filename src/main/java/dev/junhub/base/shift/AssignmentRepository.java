package dev.junhub.base.shift;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AssignmentRepository extends JpaRepository<Assignment, Long> {

    /** Everything for one week, with staff + template fetched (avoids N+1 in the grid and in ICS export). */
    @Query("""
           select a from Assignment a
           join fetch a.staff s
           join fetch a.template t
           where a.weekStart = :week
           order by t.dayOfWeek, t.startTime, s.name
           """)
    List<Assignment> findAllForWeek(@Param("week") LocalDate week);

    /**
     * Three weeks centred on {@code week} with staff + template fetched — enough for R6 (rest) to see a
     * Sunday-night close from the previous week and a Monday open in this one (ADR-0009).
     */
    @Query("""
           select a from Assignment a
           join fetch a.staff s
           join fetch a.template t
           where a.weekStart between :weekMinus1 and :weekPlus1
           order by a.weekStart, t.dayOfWeek, t.startTime, s.name
           """)
    List<Assignment> findRestWindow(@Param("weekMinus1") LocalDate weekMinus1,
                                    @Param("weekPlus1") LocalDate weekPlus1);

    Optional<Assignment> findByWeekStartAndStaffIdAndTemplateId(LocalDate weekStart, Long staffId, Long templateId);

    void deleteByWeekStart(LocalDate weekStart);

    void deleteByWeekStartAndPinnedFalse(LocalDate weekStart);
}
