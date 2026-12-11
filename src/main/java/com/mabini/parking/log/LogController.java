package com.mabini.parking.log;

import com.mabini.parking.auth.AuthUser;
import com.mabini.parking.audit.AuditService;
import com.mabini.parking.common.Roles;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.gate.SnapshotService;
import com.mabini.parking.log.dto.DeniedResponse;
import com.mabini.parking.log.dto.LogResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
public class LogController {

    private final LogService logService;
    private final SnapshotService snapshots;
    private final AuditService audit;

    public LogController(LogService logService, SnapshotService snapshots, AuditService audit) {
        this.logService = logService;
        this.snapshots = snapshots;
        this.audit = audit;
    }

    /** The user's own log book. */
    @GetMapping("/logs/me")
    @PreAuthorize(Roles.USER_ONLY)
    public List<LogResponse> mine(@AuthenticationPrincipal AuthUser current,
                                  @RequestParam(defaultValue = "50") int limit) {
        return logService.mine(current.id(), limit);
    }

    @GetMapping("/manager/logs")
    @PreAuthorize(Roles.STAFF)
    public List<LogResponse> recent(@RequestParam(defaultValue = "50") int limit) {
        return logService.recent(limit);
    }

    /** A downloadable table (CSV) of every vehicle that parked between two dates. Dates are optional: default is the last 30 days. */
    @GetMapping("/manager/logs/export")
    @PreAuthorize(Roles.STAFF)
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        byte[] file = logService.exportCsv(from, to);
        String name = "parking-log" + (from != null ? "-from-" + from : "") + (to != null ? "-to-" + to : "") + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(file);
    }

    /** A gate camera photo (staff only). Looking at one is written to the audit trail. */
    @GetMapping("/manager/gate-photo/{name}")
    @PreAuthorize(Roles.STAFF)
    public ResponseEntity<byte[]> gatePhoto(@PathVariable String name) {
        byte[] bytes = snapshots.read(name)
                .orElseThrow(() -> ApiException.notFound("PHOTO_NOT_FOUND", "That photo is not available."));
        audit.record("GATE_PHOTO_VIEWED", "PHOTO", null, name);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(bytes);
    }

    /** Deletes one gate photo (super admin only). The visit record stays. The deletion is written to the audit trail. */
    @DeleteMapping("/admin/gate-photo/{name}")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public ResponseEntity<Void> deleteGatePhoto(@PathVariable String name) {
        logService.deleteGatePhoto(name);
        audit.record("GATE_PHOTO_DELETED", "PHOTO", null, name);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/manager/denied")
    @PreAuthorize(Roles.STAFF)
    public List<DeniedResponse> denied(@RequestParam(defaultValue = "50") int limit) {
        return logService.recentDenied(limit);
    }
}
