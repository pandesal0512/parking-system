package com.mabini.parking.settings;

import com.mabini.parking.auth.AuthUser;
import com.mabini.parking.common.Roles;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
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

    public SettingsController(SettingsService service, RuntimeSettings runtime) {
        this.service = service;
        this.runtime = runtime;
    }

    @GetMapping
    public List<SettingView> list() {
        return service.list();
    }

    @PutMapping
    public List<SettingView> save(@AuthenticationPrincipal AuthUser current, @Valid @RequestBody SettingsRequest request) {
        service.update(request.values(), current.id());
        runtime.refresh();   // after the save is committed
        return service.list();
    }
}
