package com.mabini.parking.user;

import com.mabini.parking.auth.AuthUser;
import com.mabini.parking.common.Roles;
import com.mabini.parking.reservation.dto.RejectRequest;
import com.mabini.parking.user.dto.ChangeDepartmentRequest;
import com.mabini.parking.user.dto.DepartmentChangeResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class DepartmentChangeController {

    private final DepartmentChangeService changes;

    public DepartmentChangeController(DepartmentChangeService changes) {
        this.changes = changes;
    }

    /* ----- students and faculty: ask for a change, see their own requests ----- */

    @PostMapping("/users/me/department-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public DepartmentChangeResponse request(@AuthenticationPrincipal AuthUser current,
                                            @Valid @RequestBody ChangeDepartmentRequest request) {
        return changes.request(current.id(), request.department());
    }

    @GetMapping("/users/me/department-requests")
    public List<DepartmentChangeResponse> mine(@AuthenticationPrincipal AuthUser current) {
        return changes.mine(current.id());
    }

    /* ----- super admin only: approve or reject ----- */

    @GetMapping("/admin/department-requests")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public List<DepartmentChangeResponse> pending() {
        return changes.pending();
    }

    @PostMapping("/admin/department-requests/{id}/approve")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public DepartmentChangeResponse approve(@PathVariable Long id, @AuthenticationPrincipal AuthUser current) {
        return changes.approve(id, current.id());
    }

    @PostMapping("/admin/department-requests/{id}/reject")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public DepartmentChangeResponse reject(@PathVariable Long id, @AuthenticationPrincipal AuthUser current,
                                           @Valid @RequestBody(required = false) RejectRequest body) {
        return changes.reject(id, current.id(), body == null ? null : body.note());
    }
}
