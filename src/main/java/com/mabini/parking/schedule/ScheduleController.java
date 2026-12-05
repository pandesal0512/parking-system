package com.mabini.parking.schedule;

import com.mabini.parking.audit.AuditService;
import com.mabini.parking.auth.AuthUser;
import com.mabini.parking.common.Roles;
import com.mabini.parking.common.enums.CardStatus;
import com.mabini.parking.reservation.dto.RejectRequest;
import com.mabini.parking.schedule.dto.AutoReserveRequest;
import com.mabini.parking.schedule.dto.CardResponse;
import com.mabini.parking.schedule.dto.PlanDay;
import com.mabini.parking.schedule.dto.ReserveRequest;
import com.mabini.parking.schedule.dto.ReserveResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api")
public class ScheduleController {

    private final CardService cardService;
    private final AuditService audit;
    private final ScheduleService scheduleService;

    public ScheduleController(CardService cardService, ScheduleService scheduleService, AuditService audit) {
        this.audit = audit;
        this.cardService = cardService;
        this.scheduleService = scheduleService;
    }

    /* ----- a student's own card and class days (the owner always comes from the login token) ----- */

    @GetMapping("/schedule/card")
    @PreAuthorize(Roles.USER_ONLY)
    public CardResponse myCard(@AuthenticationPrincipal AuthUser current) {
        return cardService.mine(current.id());
    }

    @PostMapping(path = "/schedule/card", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Roles.USER_ONLY)
    @ResponseStatus(HttpStatus.CREATED)
    public CardResponse uploadCard(@AuthenticationPrincipal AuthUser current, @RequestParam("file") MultipartFile file) {
        return cardService.upload(current.id(), file);
    }

    @GetMapping("/schedule/plan")
    @PreAuthorize(Roles.USER_ONLY)
    public List<PlanDay> plan(@AuthenticationPrincipal AuthUser current) {
        return scheduleService.plan(current.id());
    }

    @PostMapping("/schedule/reserve")
    @PreAuthorize(Roles.USER_ONLY)
    public List<ReserveResult> reserve(@AuthenticationPrincipal AuthUser current,
                                       @Valid @RequestBody ReserveRequest request) {
        return scheduleService.reserve(current.id(), request.dates());
    }

    /** Turns automatic booking of the class days on or off (on by default). Turning it on books the class days right away. */
    @PostMapping("/schedule/auto")
    @PreAuthorize(Roles.USER_ONLY)
    public CardResponse setAuto(@AuthenticationPrincipal AuthUser current, @Valid @RequestBody AutoReserveRequest request) {
        CardResponse card = cardService.setAutoReserve(current.id(), request.enabled());
        if (request.enabled() && card.status() == CardStatus.APPROVED) {
            scheduleService.autoReserve(current.id(), true);
        }
        return card;
    }

    /* ----- super admin: review the cards ----- */

    @GetMapping("/admin/cards")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public List<CardResponse> list(@RequestParam(required = false) CardStatus status) {
        return cardService.list(status);
    }

    @GetMapping("/admin/cards/{id}/file")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public ResponseEntity<byte[]> file(@PathVariable Long id) {
        CardService.StoredCard stored = cardService.file(id);
        audit.record("CARD_VIEWED", "CARD", id, null);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"registration-card-" + stored.ownerUsername() + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(stored.bytes());
    }

    @PostMapping("/admin/cards/{id}/approve")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public CardResponse approve(@AuthenticationPrincipal AuthUser current, @PathVariable Long id) {
        CardResponse approved = cardService.approve(id, current.id());
        // After the approval is saved, book the student's class days (unless they turned that off).
        // This is not part of the approval's transaction: a day that cannot be booked must never undo the approval.
        scheduleService.autoReserve(cardService.ownerId(id), true);
        return approved;
    }

    @PostMapping("/admin/cards/{id}/reject")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public CardResponse reject(@AuthenticationPrincipal AuthUser current, @PathVariable Long id,
                               @Valid @RequestBody(required = false) RejectRequest request) {
        return cardService.reject(id, current.id(), request == null ? null : request.note());
    }
}
