package com.mabini.parking.pilot;

import com.mabini.parking.common.Roles;
import com.mabini.parking.pilot.dto.PilotDtos;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/** The pilot test, for the super admin only. The Pilot test page is the only screen that uses these. */
@RestController
@RequestMapping("/api/pilot")
public class PilotController {

    private final PilotService pilot;
    private final Clock clock;

    public PilotController(PilotService pilot, Clock clock) {
        this.pilot = pilot;
        this.clock = clock;
    }

    @GetMapping("/status")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public PilotDtos.Status status() {
        return pilot.status();
    }

    @PostMapping("/start")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public PilotDtos.Status start(@org.springframework.security.core.annotation.AuthenticationPrincipal
                                  com.mabini.parking.auth.AuthUser user) {
        pilot.start(user.id());
        return pilot.status();
    }

    @PostMapping("/stop")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public PilotDtos.Status stop(@org.springframework.security.core.annotation.AuthenticationPrincipal
                                 com.mabini.parking.auth.AuthUser user) {
        pilot.stop(user.id());
        return pilot.status();
    }

    @GetMapping("/summary")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public PilotDtos.Summary summary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return pilot.summary(pilot.between(from(from), to(to)));
    }

    @GetMapping("/scans")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public List<PilotDtos.Row> scans(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return pilot.between(from(from), to(to)).stream().limit(2000).map(PilotDtos.Row::from).toList();
    }

    /** Every scan of the range as a CSV file (the table on the page is limited to 2000 rows, this is not). */
    @GetMapping("/export.csv")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public org.springframework.http.ResponseEntity<byte[]> export(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate start = from(from);
        LocalDate end = to(to);
        byte[] body = ("\uFEFF" + pilot.csv(start, end)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"field-test-scans-" + start + "-to-" + end + ".csv\"")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(body);
    }

    /** Fix a wrong plate (or card number) on one scan. */
    @org.springframework.web.bind.annotation.PutMapping("/scans/{id}")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public PilotDtos.Row correct(@org.springframework.web.bind.annotation.PathVariable Long id,
                                 @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody
                                 PilotDtos.CorrectRequest request,
                                 @org.springframework.security.core.annotation.AuthenticationPrincipal
                                 com.mabini.parking.auth.AuthUser user) {
        return pilot.correct(id, request.identifier(), user.id());
    }

    @DeleteMapping("/scans")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public java.util.Map<String, Integer> deleteAll(
            @org.springframework.security.core.annotation.AuthenticationPrincipal
            com.mabini.parking.auth.AuthUser user) {
        return java.util.Map.of("deleted", pilot.deleteAll(user.id()));
    }

    private LocalDate from(LocalDate from) {
        return from != null ? from : LocalDate.now(clock);
    }

    private LocalDate to(LocalDate to) {
        return to != null ? to : LocalDate.now(clock);
    }
}
