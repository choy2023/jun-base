package dev.junhub.base.shift;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * RFC 5545 text/calendar export. No library — the format is small and the pitfalls are well known:
 * CRLF line endings, TEXT escaping (, ; \ newline), TZID-qualified local date-times, and a stable UID so
 * re-importing an updated rota replaces events instead of duplicating them.
 */
@Component
public class IcsBuilder {

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneId.of("UTC"));
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");

    private final AssignmentRepository assignments;
    private final DayNoteRepository dayNotes;
    private final ZoneId zone;
    private final String domain;

    public IcsBuilder(AssignmentRepository assignments,
                      DayNoteRepository dayNotes,
                      @Value("${shift.timezone:Pacific/Auckland}") String zone,
                      @Value("${base.ics-domain:junhub.dev}") String domain) {
        this.assignments = assignments;
        this.dayNotes = dayNotes;
        this.zone = ZoneId.of(zone);
        this.domain = domain;
    }

    @Transactional(readOnly = true)
    public String build(LocalDate firstMonday, int weeks, Long staffFilter) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("BEGIN:VCALENDAR\r\n");
        sb.append("VERSION:2.0\r\n");
        sb.append("PRODID:-//junhub//shift-planner//EN\r\n");
        sb.append("CALSCALE:GREGORIAN\r\n");
        sb.append("METHOD:PUBLISH\r\n");
        sb.append("X-WR-TIMEZONE:").append(zone.getId()).append("\r\n");

        ZonedDateTime now = ZonedDateTime.now(zone);
        // NOTE days carry their text into the event DESCRIPTION (ADR-0011); CLOSED days have no events to begin with.
        Map<LocalDate, String> notes = new HashMap<>();
        for (DayNote n : dayNotes.findByDayBetweenOrderByDay(firstMonday, firstMonday.plusWeeks(weeks).minusDays(1))) {
            if (n.getKind() == DayNote.Kind.NOTE && !n.getNote().isBlank()) {
                notes.put(n.getDay(), n.getNote());
            }
        }
        for (int w = 0; w < weeks; w++) {
            LocalDate monday = firstMonday.plusWeeks(w);
            for (Assignment a : assignments.findAllForWeek(monday)) {
                if (staffFilter != null && !a.getStaff().getId().equals(staffFilter)) {
                    continue;
                }
                appendEvent(sb, a, monday, now, notes.get(monday.plusDays(a.getTemplate().getDayOfWeek())));
            }
        }
        sb.append("END:VCALENDAR\r\n");
        return sb.toString();
    }

    private void appendEvent(StringBuilder sb, Assignment a, LocalDate monday, ZonedDateTime now, String dayNote) {
        ShiftTemplate t = a.getTemplate();
        // endDateTime applies the +1 day for overnight shifts (ADR-0009) — one VEVENT, correct duration.
        ZonedDateTime start = t.startDateTime(monday).atZone(zone);
        ZonedDateTime end = t.endDateTime(monday).atZone(zone);
        String summary = escape(a.getStaff().getName() + " — " + RuleValidator.label(t));
        String description = escape("Shift: " + RuleValidator.label(t) + (a.isPinned() ? " (manual)" : "")
                + (dayNote == null ? "" : " — " + dayNote));

        sb.append("BEGIN:VEVENT\r\n");
        sb.append("UID:").append(monday).append('-').append(a.getStaff().getId()).append('-').append(t.getId())
                .append('@').append(domain).append("\r\n");
        sb.append("DTSTAMP:").append(UTC.format(now)).append("\r\n");
        sb.append("DTSTART;TZID=").append(zone.getId()).append(':').append(LOCAL.format(start)).append("\r\n");
        sb.append("DTEND;TZID=").append(zone.getId()).append(':').append(LOCAL.format(end)).append("\r\n");
        sb.append("SUMMARY:").append(fold(summary)).append("\r\n");
        sb.append("DESCRIPTION:").append(fold(description)).append("\r\n");
        sb.append("END:VEVENT\r\n");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n");
    }

    /** RFC 5545 §3.1: fold at 75 octets with CRLF + one space. Our content is ASCII after escaping, so chars ≈ octets. */
    private static String fold(String s) {
        if (s.length() <= 70) {
            return s;
        }
        StringBuilder out = new StringBuilder(s.length() + 16);
        int lineStart = 0;
        for (int i = 0; i < s.length(); i++) {
            if (i - lineStart >= 70) {
                out.append(s, lineStart, i).append("\r\n ");
                lineStart = i;
            }
        }
        out.append(s, lineStart, s.length());
        return out.toString();
    }
}
