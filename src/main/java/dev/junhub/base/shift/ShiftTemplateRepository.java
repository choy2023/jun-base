package dev.junhub.base.shift;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ShiftTemplateRepository extends JpaRepository<ShiftTemplate, Long> {
    List<ShiftTemplate> findByActiveTrueOrderByDayOfWeekAscStartTimeAsc();
}
