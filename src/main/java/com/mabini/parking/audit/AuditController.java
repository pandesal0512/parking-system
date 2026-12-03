package com.mabini.parking.audit;

import com.mabini.parking.audit.dto.AuditResponse;
import com.mabini.parking.common.Roles;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class AuditController {

    private final AuditEntryRepository entries;

    public AuditController(AuditEntryRepository entries) {
        this.entries = entries;
    }

    /** The 200 most recent staff actions and views, newest first. Only the super admin reads the trail. */
    @GetMapping("/admin/audit")
    @PreAuthorize(Roles.SUPER_ADMIN_ONLY)
    public List<AuditResponse> recent() {
        return entries.findTop200ByOrderByCreatedAtDesc().stream().map(AuditResponse::from).toList();
    }
}
