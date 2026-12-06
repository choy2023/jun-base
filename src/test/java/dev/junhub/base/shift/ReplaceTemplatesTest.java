package dev.junhub.base.shift;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** replaceTemplates must be idempotent: PUT [a,b] then PUT [a,b] again yields 2 rows, not 4. */
@SpringBootTest
@Transactional
class ReplaceTemplatesTest {

    @Autowired ShiftService service;
    @Autowired ShiftTemplateRepository repo;

    @Test
    void replaceTwiceDoesNotDuplicate() {
        var in = List.of(
                new ShiftDtos.TemplateIn(null, 0, LocalTime.parse("09:00"), LocalTime.parse("17:00"), 2, "Open", true),
                new ShiftDtos.TemplateIn(null, 1, LocalTime.parse("09:00"), LocalTime.parse("17:00"), 1, null, true));
        service.replaceTemplates(in);
        assertThat(repo.count()).isEqualTo(2);
        service.replaceTemplates(in);
        assertThat(repo.count()).as("second identical PUT must not add rows").isEqualTo(2);
        // second PUT carries the ids from the first response → updates in place, still 2 rows
        var first = service.replaceTemplates(in);
        var withIds = first.stream().map(t -> new ShiftDtos.TemplateIn(t.id(), t.dayOfWeek(), t.startTime(), t.endTime(), t.headcount(), t.label(), t.active())).toList();
        service.replaceTemplates(withIds);
        assertThat(repo.count()).as("PUT with ids must update, not insert").isEqualTo(2);
        // drop one id → exactly that row is deleted
        service.replaceTemplates(List.of(withIds.get(0)));
        assertThat(repo.count()).as("dropping one id deletes it").isEqualTo(1);
        assertThat(repo.findAll()).extracting(ShiftTemplate::getId).containsExactly(withIds.get(0).id());
        // an unknown id is a client error, not a silent insert
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                service.replaceTemplates(List.of(new ShiftDtos.TemplateIn(99999L, 0, LocalTime.parse("09:00"), LocalTime.parse("17:00"), 1, null, true))))
                .isInstanceOf(jakarta.persistence.EntityNotFoundException.class);
        service.replaceTemplates(List.of());
        service.replaceTemplates(List.of());
        assertThat(repo.count()).isZero();
    }
}
