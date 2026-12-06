package dev.junhub.base.shift;

import jakarta.persistence.EntityNotFoundException;
import dev.junhub.base.shift.ShiftDtos.StaffOut;
import dev.junhub.base.shift.ShiftDtos.StaffIn;
import dev.junhub.base.shift.ShiftDtos.TemplateOut;
import dev.junhub.base.shift.ShiftDtos.TemplateIn;
import dev.junhub.base.shift.ShiftDtos.AssignmentIn;
import dev.junhub.base.shift.ShiftDtos.AssignmentOut;
import dev.junhub.base.shift.ShiftDtos.WeekView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Service
@Transactional
public class ShiftService {

    private final StaffRepository staffRepo;
    private final ShiftTemplateRepository templateRepo;
    private final AssignmentRepository assignmentRepo;

    public ShiftService(StaffRepository staffRepo, ShiftTemplateRepository templateRepo, AssignmentRepository assignmentRepo) {
        this.staffRepo = staffRepo;
        this.templateRepo = templateRepo;
        this.assignmentRepo = assignmentRepo;
    }

    // ---------------------------------------------------------------- staff

    @Transactional(readOnly = true)
    public List<StaffOut> staff() {
        return staffRepo.findAll().stream().map(ShiftService::toOut).toList();
    }

    /** Replace-all semantics: the client owns the full list (small N, simplest consistency story). */
    public List<StaffOut> replaceStaff(List<StaffIn> input) {
        Map<Long, Staff> byId = new HashMap<>();
        for (Staff s : staffRepo.findAll()) {
            byId.put(s.getId(), s);
        }
        List<Staff> kept = new ArrayList<>();
        for (StaffIn in : input) {
            Staff s = in.id() == null ? new Staff() : byId.remove(in.id());
            if (s == null) {
                throw new EntityNotFoundException("staff " + in.id());
            }
            s.setName(in.name());
            s.setMaxHoursPerWeek(in.maxHoursPerWeek());
            s.setMinHoursPerWeek(in.minHoursPerWeek());
            s.setAvailability(new ArrayList<>(in.availability()));
            s.setActive(in.active() == null || in.active());
            s.setRole(StaffRole.parse(in.role()));
            kept.add(s);
        }
        // Whatever is still in byId was not in the payload → delete (assignments cascade at the DB).
        staffRepo.deleteAllById(byId.keySet());
        staffRepo.flush(); // push deletes before inserts so Hibernate never re-inserts a stale id
        return staffRepo.saveAll(kept).stream().map(ShiftService::toOut).toList();
    }

    // ---------------------------------------------------------------- templates

    @Transactional(readOnly = true)
    public List<TemplateOut> templates() {
        return templateRepo.findByActiveTrueOrderByDayOfWeekAscStartTimeAsc().stream().map(ShiftService::toOut).toList();
    }

    public List<TemplateOut> replaceTemplates(List<TemplateIn> input) {
        Map<Long, ShiftTemplate> byId = new HashMap<>();
        for (ShiftTemplate t : templateRepo.findAll()) {
            byId.put(t.getId(), t);
        }
        List<ShiftTemplate> kept = new ArrayList<>();
        for (TemplateIn in : input) {
            ShiftTemplate t = in.id() == null ? new ShiftTemplate() : byId.remove(in.id());
            if (t == null) {
                throw new EntityNotFoundException("template " + in.id());
            }
            t.setDayOfWeek(in.dayOfWeek());
            t.setStartTime(in.startTime());
            t.setEndTime(in.endTime());
            t.setHeadcount(in.headcount());
            t.setLabel(blankToNull(in.label()));
            t.setActive(in.active() == null || in.active());
            kept.add(t);
        }
        templateRepo.deleteAllById(byId.keySet());
        templateRepo.flush();
        return templateRepo.saveAll(kept).stream().map(ShiftService::toOut).toList();
    }

    // ---------------------------------------------------------------- assignments

    @Transactional(readOnly = true)
    public WeekView week(LocalDate anyDate) {
        LocalDate weekStart = mondayOf(anyDate);
        List<Assignment> rows = assignmentRepo.findAllForWeek(weekStart);
        List<ShiftTemplate> active = templateRepo.findByActiveTrueOrderByDayOfWeekAscStartTimeAsc();
        Map<Long, Staff> staffById = new HashMap<>();
        for (Assignment a : rows) {
            staffById.put(a.getStaff().getId(), a.getStaff());
        }
        // R6 needs the neighbours: a Sunday close at 02:00 and a Monday open at 10:20 are 8h20m apart.
        List<Assignment> restWindow = assignmentRepo.findRestWindow(weekStart.minusWeeks(1), weekStart.plusWeeks(1));
        List<RuleValidator.Violation> v = RuleValidator.validate(weekStart, active, restWindow, staffById);
        int required = active.stream().mapToInt(ShiftTemplate::getHeadcount).sum();
        return new WeekView(weekStart, rows.stream().map(ShiftService::toOut).toList(), v, required, rows.size());
    }

    /** Replace the whole week. Rows with pinned=true are kept as pinned; rows with pinned=false are auto rows the client moved by hand → pinned. */
    public WeekView replaceWeek(LocalDate weekStart, List<AssignmentIn> input) {
        LocalDate monday = mondayOf(weekStart);
        assignmentRepo.deleteByWeekStart(monday);
        assignmentRepo.flush();
        for (AssignmentIn in : input) {
            Staff s = staffRepo.findById(in.staffId()).orElseThrow(() -> new EntityNotFoundException("staff " + in.staffId()));
            ShiftTemplate t = templateRepo.findById(in.templateId()).orElseThrow(() -> new EntityNotFoundException("template " + in.templateId()));
            Assignment a = new Assignment();
            a.setWeekStart(monday);
            a.setStaff(s);
            a.setTemplate(t);
            a.setPinned(in.pinned());
            assignmentRepo.save(a);
        }
        return week(monday);
    }

    /** Auto-fill: keep pinned rows, rebuild the rest. */
    public AutoResultView auto(LocalDate weekStart, long seed) {
        LocalDate monday = mondayOf(weekStart);
        List<Assignment> existing = assignmentRepo.findRestWindow(monday.minusWeeks(1), monday.plusWeeks(1));
        List<ShiftTemplate> active = templateRepo.findByActiveTrueOrderByDayOfWeekAscStartTimeAsc();
        List<Staff> staff = staffRepo.findByActiveTrueOrderByName();

        Scheduler.Result r = Scheduler.schedule(monday, active, staff, existing, new Random(seed));

        // rebuild the week: pinned rows from `existing`, auto rows from the scheduler
        assignmentRepo.deleteByWeekStart(monday);
        assignmentRepo.flush();
        for (Assignment a : r.assignments()) {
            a.setId(null);
            assignmentRepo.save(a);
        }
        return new AutoResultView(r.assignedCount(), r.unfilledSlots().size(),
                r.unfilledSlots().stream().map(ShiftService::toOut).toList(), week(monday));
    }

    public record AutoResultView(int assigned, int unfilled, List<TemplateOut> unfilledSlots, WeekView week) {}

    // ---------------------------------------------------------------- helpers

    public static LocalDate mondayOf(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    static StaffOut toOut(Staff s) {
        return new StaffOut(s.getId(), s.getName(), s.getMaxHoursPerWeek(), s.getMinHoursPerWeek(), s.getAvailability(), s.isActive(), s.getRole());
    }

    static TemplateOut toOut(ShiftTemplate t) {
        return new TemplateOut(t.getId(), t.getDayOfWeek(), t.getStartTime(), t.getEndTime(), t.getHeadcount(), t.getLabel(), t.isActive());
    }

    static AssignmentOut toOut(Assignment a) {
        ShiftTemplate t = a.getTemplate();
        return new AssignmentOut(a.getId(), a.getStaff().getId(), a.getStaff().getName(), t.getId(),
                t.getDayOfWeek(), t.getStartTime(), t.getEndTime(), t.minutes(), t.getLabel(), a.isPinned());
    }
}
