package dev.junhub.base.shift;

import jakarta.persistence.EntityNotFoundException;
import dev.junhub.base.shift.ShiftDtos.StaffOut;
import dev.junhub.base.shift.ShiftDtos.StaffIn;
import dev.junhub.base.shift.ShiftDtos.TemplateOut;
import dev.junhub.base.shift.ShiftDtos.TemplateIn;
import dev.junhub.base.shift.ShiftDtos.AssignmentIn;
import dev.junhub.base.shift.ShiftDtos.AssignmentOut;
import dev.junhub.base.shift.ShiftDtos.DayNoteIn;
import dev.junhub.base.shift.ShiftDtos.DayNoteOut;
import dev.junhub.base.shift.ShiftDtos.DayNotesResult;
import dev.junhub.base.shift.ShiftDtos.WeekView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Service
@Transactional
public class ShiftService {

    private final StaffRepository staffRepo;
    private final ShiftTemplateRepository templateRepo;
    private final AssignmentRepository assignmentRepo;
    private final DayNoteRepository dayNoteRepo;

    public ShiftService(StaffRepository staffRepo, ShiftTemplateRepository templateRepo, AssignmentRepository assignmentRepo,
                        DayNoteRepository dayNoteRepo) {
        this.staffRepo = staffRepo;
        this.templateRepo = templateRepo;
        this.assignmentRepo = assignmentRepo;
        this.dayNoteRepo = dayNoteRepo;
    }

    // ---------------------------------------------------------------- day notes (ADR-0011)

    /**
     * The templates that actually apply to the week starting at {@code weekStart}: active, minus any whose
     * weekday falls on a CLOSED date **inside that week**. Pure, same inputs → same list, which is what keeps
     * R5 and the scheduler in agreement. Dates outside the week are ignored, so the function is safe even if a
     * caller hands it a broader set.
     */
    static List<ShiftTemplate> effectiveTemplates(List<ShiftTemplate> active, LocalDate weekStart, java.util.Set<LocalDate> closedDates) {
        if (closedDates.isEmpty()) {
            return active;
        }
        List<ShiftTemplate> out = new ArrayList<>(active.size());
        for (ShiftTemplate t : active) {
            LocalDate shiftDate = weekStart.plusDays(t.getDayOfWeek()); // dayOfWeek is 0..6 (CHECK), so always inside the week
            if (!closedDates.contains(shiftDate)) {
                out.add(t);
            }
        }
        return out;
    }

    private java.util.Set<LocalDate> closedDatesIn(LocalDate weekStart) {
        java.util.Set<LocalDate> out = new java.util.HashSet<>();
        for (DayNote n : dayNoteRepo.findByDayBetweenOrderByDay(weekStart, weekStart.plusDays(6))) {
            if (n.getKind() == DayNote.Kind.CLOSED) {
                out.add(n.getDay());
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<DayNoteOut> dayNotes(LocalDate from, LocalDate to) {
        return dayNoteRepo.findByDayBetweenOrderByDay(from, to).stream().map(ShiftService::toOut).toList();
    }

    /**
     * Upsert one note (one row per date). Closing a day that already has assignments removes them in the same
     * transaction, so the week view never shows shifts on a day the shop is shut. Removing a note does not
     * resurrect them (ADR-0011).
     */
    public DayNotesResult putDayNote(DayNoteIn in) {
        DayNote.Kind kind;
        try {
            kind = DayNote.Kind.valueOf(in.kind().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("kind must be CLOSED or NOTE");
        }
        DayNote n = dayNoteRepo.findById(in.day()).orElseGet(DayNote::new);
        n.setDay(in.day());
        n.setKind(kind);
        n.setNote(in.note() == null ? "" : in.note().trim());
        dayNoteRepo.save(n);

        int removed = 0;
        if (kind == DayNote.Kind.CLOSED) {
            LocalDate monday = mondayOf(in.day());
            int dow = in.day().getDayOfWeek().getValue() - 1;
            List<Assignment> rows = new ArrayList<>();
            for (Assignment a : assignmentRepo.findAllForWeek(monday)) {
                if (a.getTemplate().getDayOfWeek() == dow) {
                    rows.add(a);
                }
            }
            if (!rows.isEmpty()) {
                assignmentRepo.deleteAll(rows);
                assignmentRepo.flush();
                removed = rows.size();
            }
        }
        return new DayNotesResult(dayNotes(in.day().minusDays(31), in.day().plusDays(31)), removed);
    }

    @Transactional(readOnly = true)
    public List<DayNoteOut> allDayNotes() {
        return dayNoteRepo.findAllByOrderByDay().stream().map(ShiftService::toOut).toList();
    }

    public void deleteDayNote(LocalDate day) {
        dayNoteRepo.deleteById(day);
    }

    static DayNoteOut toOut(DayNote n) {
        return new DayNoteOut(n.getDay(), n.getKind().name(), n.getNote());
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
            s.setShiftTypes(in.shiftTypes() == null ? new ArrayList<>()
                    : new ArrayList<>(in.shiftTypes().stream().map(String::trim).filter(x -> !x.isEmpty()).distinct().toList()));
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
        List<ShiftTemplate> active = effectiveTemplates(templateRepo.findByActiveTrueOrderByDayOfWeekAscStartTimeAsc(), weekStart, closedDatesIn(weekStart));
        Map<Long, Staff> staffById = new HashMap<>();
        for (Assignment a : rows) {
            staffById.put(a.getStaff().getId(), a.getStaff());
        }
        // R6 needs the neighbours: a Sunday close at 02:00 and a Monday open at 10:20 are 8h20m apart.
        List<Assignment> restWindow = assignmentRepo.findRestWindow(weekStart.minusWeeks(1), weekStart.plusWeeks(1));
        List<RuleValidator.Violation> v = RuleValidator.validate(weekStart, active, restWindow, staffById);
        int required = active.stream().mapToInt(ShiftTemplate::getHeadcount).sum();
        List<DayNoteOut> notes = dayNoteRepo.findByDayBetweenOrderByDay(weekStart, weekStart.plusDays(6)).stream().map(ShiftService::toOut).toList();
        return new WeekView(weekStart, rows.stream().map(ShiftService::toOut).toList(), v, required, rows.size(), notes);
    }

    /**
     * Read-only month view: every assignment whose weekStart is one of the Mondays covering {@code month}
     * (4-6 weeks), plus the day notes in that date range and per-staff totals. No validation here.
     */
    @Transactional(readOnly = true)
    public ShiftDtos.MonthView month(YearMonth ym) {
        List<LocalDate> weeks = mondaysCovering(ym);
        LocalDate from = weeks.get(0), to = weeks.get(weeks.size() - 1).plusDays(6);
        List<Assignment> rows = assignmentRepo.findRestWindow(from, weeks.get(weeks.size() - 1));
        Map<Long, ShiftDtos.MonthStaff> per = new LinkedHashMap<>();
        for (Staff s : staffRepo.findByActiveTrueOrderByName()) {
            per.put(s.getId(), new ShiftDtos.MonthStaff(s.getId(), s.getName(), s.getRole().name(), 0, 0));
        }
        int total = 0;
        for (Assignment a : rows) {
            ShiftDtos.MonthStaff m = per.get(a.getStaff().getId());
            int mins = a.getTemplate().minutes();
            if (m != null) per.put(a.getStaff().getId(), new ShiftDtos.MonthStaff(m.staffId(), m.name(), m.role(), m.minutes() + mins, m.shifts() + 1));
            total += mins;
        }
        List<DayNoteOut> notes = dayNoteRepo.findByDayBetweenOrderByDay(from, to).stream().map(ShiftService::toOut).toList();
        List<ShiftDtos.MonthAssignment> flat = new ArrayList<>(rows.size());
        for (Assignment a : rows) {
            ShiftTemplate t = a.getTemplate();
            flat.add(new ShiftDtos.MonthAssignment(a.getId(), a.getWeekStart().plusDays(t.getDayOfWeek()),
                    a.getStaff().getId(), a.getStaff().getName(), t.minutes(), t.getLabel(), t.getStartTime(), t.getEndTime(), a.isPinned()));
        }
        return new ShiftDtos.MonthView(ym.atDay(1), weeks, flat, notes, new ArrayList<>(per.values()), total);
    }

    /** Replace the whole week. Rows with pinned=true are kept as pinned; rows with pinned=false are auto rows the client moved by hand → pinned. */
    public WeekView replaceWeek(LocalDate weekStart, List<AssignmentIn> input) {
        LocalDate monday = mondayOf(weekStart);
        assignmentRepo.deleteByWeekStart(monday);
        assignmentRepo.flush();
        for (AssignmentIn in : input) {
            Staff s = staffRepo.findById(in.staffId()).orElseThrow(() -> new EntityNotFoundException("staff " + in.staffId()));
            ShiftTemplate t = templateRepo.findById(in.templateId()).orElseThrow(() -> new EntityNotFoundException("template " + in.templateId()));
            LocalDate shiftDate = monday.plusDays(t.getDayOfWeek());
            if (closedDatesIn(monday).contains(shiftDate)) {
                throw new IllegalArgumentException(shiftDate + " is closed");
            }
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
        List<ShiftTemplate> active = effectiveTemplates(templateRepo.findByActiveTrueOrderByDayOfWeekAscStartTimeAsc(), monday, closedDatesIn(monday));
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

    /** The Mondays whose weeks intersect {@code ym}, 4 to 6 of them. Pure. */
    public static List<LocalDate> mondaysCovering(YearMonth ym) {
        List<LocalDate> weeks = new ArrayList<>();
        for (LocalDate w = mondayOf(ym.atDay(1)); !w.isAfter(ym.atEndOfMonth()); w = w.plusWeeks(1)) {
            weeks.add(w);
        }
        return weeks;
    }

    public static LocalDate mondayOf(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    static StaffOut toOut(Staff s) {
        return new StaffOut(s.getId(), s.getName(), s.getMaxHoursPerWeek(), s.getMinHoursPerWeek(), s.getAvailability(), s.isActive(), s.getRole(), s.getShiftTypes());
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
