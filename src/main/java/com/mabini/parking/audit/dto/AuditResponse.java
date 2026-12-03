package com.mabini.parking.audit.dto;

import com.mabini.parking.audit.AuditEntry;

import java.time.LocalDateTime;

public record AuditResponse(
        Long id,
        LocalDateTime at,
        String who,
        String action,
        String target,
        String details) {

    public static AuditResponse from(AuditEntry e) {
        String target = e.getTargetId() == null ? e.getTargetType() : e.getTargetType() + " " + e.getTargetId();
        return new AuditResponse(e.getId(), e.getCreatedAt(), e.getActorUsername(),
                e.getAction(), target, e.getDetails());
    }
}
