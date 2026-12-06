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

    Optional<Assignment> findByWeekStartAndStaffIdAndTemplateId(LocalDate weekStart, Long staffId, Long templateId);

    void deleteByWeekStart(LocalDate weekStart);

    void deleteByWeekStartAndPinnedFalse(LocalDate weekStart);
}
