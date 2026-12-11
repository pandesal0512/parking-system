package com.mabini.parking.settings;

import com.mabini.parking.auth.AuthUser;
import com.mabini.parking.common.Roles;
import com.mabini.parking.retention.RetentionService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Admin settings: the numbers and switches that control how the system behaves. Super admin only. */
@RestController
@RequestMapping("/api/admin/settings")
@PreAuthorize(Roles.SUPER_ADMIN_ONLY)
public class SettingsController {

    private final SettingsService service;
    private final RuntimeSettings runtime;
    private final RetentionService retention;

    public SettingsController(SettingsService service, RuntimeSettings runtime, RetentionService retention) {
        this.service = service;
        this.runtime = runtime;
        this.retention = retention;
    }

    @GetMapping
    public List<SettingView> list() {
        return service.list();
    }

    /** What the next cleanup would delete if these retention values were saved. Nothing is saved or deleted. */
    @PostMapping("/retention-preview")
    public RetentionService.Counts retentionPreview(@Valid @RequestBody SettingsRequest request) {
        return retention.previewProposed(request.values());
    }

    @PutMapping
    public List<SettingView> save(@AuthenticationPrincipal AuthUser current, @Valid @RequestBody SettingsRequest request) {
        service.update(request.values(), current.id());
        runtime.refresh();   // after the save is committed
        return service.list();
    }
}
