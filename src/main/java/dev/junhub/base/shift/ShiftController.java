package dev.junhub.base.shift;

import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@RestController
@Validated
@RequestMapping("/api/shift")
public class ShiftController {

    private final ShiftService service;
    private final IcsBuilder ics;

    public ShiftController(ShiftService service, IcsBuilder ics) {
        this.service = service;
        this.ics = ics;
    }

    // ---- staff
    @GetMapping("/staff")
    public List<ShiftDtos.StaffOut> staff() {
        return service.staff();
    }

    @PutMapping("/staff")
    public List<ShiftDtos.StaffOut> putStaff(@RequestBody @Valid List<ShiftDtos.StaffIn> input) {
        return service.replaceStaff(input);
    }

    // ---- templates
    @GetMapping("/templates")
    public List<ShiftDtos.TemplateOut> templates() {
        return service.templates();
    }

    @PutMapping("/templates")
    public List<ShiftDtos.TemplateOut> putTemplates(@RequestBody @Valid List<ShiftDtos.TemplateIn> input) {
        return service.replaceTemplates(input);
    }

    // ---- week
    @GetMapping("/week")
    public ShiftDtos.WeekView week(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.week(date);
    }

    @PutMapping("/week")
    public ShiftDtos.WeekView putWeek(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
                                      @RequestBody @Valid List<ShiftDtos.AssignmentIn> input) {
        return service.replaceWeek(weekStart, input);
    }

    @PostMapping("/auto")
    public ShiftService.AutoResultView auto(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
                                            @RequestParam(defaultValue = "0") long seed) {
        return service.auto(weekStart, seed);
    }

    // ---- ICS
    @GetMapping(value = "/ics", produces = "text/calendar; charset=UTF-8")
    public ResponseEntity<String> ics(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
                                      @RequestParam(required = false) Long staffId,
                                      @RequestParam(defaultValue = "1") int weeks) {
        LocalDate monday = ShiftService.mondayOf(weekStart);
        String body = ics.build(monday, Math.max(1, Math.min(weeks, 8)), staffId);
        String name = staffId == null ? "rota-" + monday + ".ics" : "rota-" + monday + "-" + staffId + ".ics";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(MediaType.parseMediaType("text/calendar; charset=UTF-8"))
                .body(body);
    }
}
