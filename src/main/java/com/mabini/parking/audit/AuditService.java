package com.mabini.parking.audit;

import com.mabini.parking.auth.AuthUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * Records who did what. The person is taken from the signed-in request, so callers only say what happened.
 * Entries are written in the same transaction as the action, so an action that fails leaves no entry.
 */
@Service
public class AuditService {

    private static final int MAX_DETAILS = 255;

    private final AuditEntryRepository entries;
    private final Clock clock;

    public AuditService(AuditEntryRepository entries, Clock clock) {
        this.entries = entries;
        this.clock = clock;
    }

    /** A sign-in event. Nobody is signed in yet, so the person is named here. The username is cut to fit and never holds a password. */
    public void recordSignIn(Long actorId, String username, String action, String details) {
        String name = username == null || username.isBlank() ? "(blank)" : username.trim();
        if (name.length() > 30) {
            name = name.substring(0, 30);
        }
        entries.save(new AuditEntry(LocalDateTime.now(clock), actorId, name, action, "ACCOUNT",
                actorId == null ? null : String.valueOf(actorId), details));
    }

    /** action: for example VEHICLE_APPROVED. targetType: for example VEHICLE. targetId: the id, or null. */
    public void record(String action, String targetType, Object targetId, String details) {
        Long actorId = null;
        String actor = "system";
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser user) {
            actorId = user.id();
            actor = user.username();
        }
        String text = details == null ? null
                : details.length() > MAX_DETAILS ? details.substring(0, MAX_DETAILS) : details;
        entries.save(new AuditEntry(LocalDateTime.now(clock), actorId, actor, action, targetType,
                targetId == null ? null : String.valueOf(targetId), text));
    }
}
