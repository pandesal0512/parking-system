package com.mabini.parking.retention;

import com.mabini.parking.audit.AuditEntryRepository;
import com.mabini.parking.audit.AuditService;
import com.mabini.parking.gate.SnapshotService;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.config.AppProperties;
import com.mabini.parking.log.AccessLogRepository;
import com.mabini.parking.log.DeniedAttemptRepository;
import com.mabini.parking.penalty.PenaltyRepository;
import com.mabini.parking.schedule.CardService;
import com.mabini.parking.settings.RuntimeSettings;
import com.mabini.parking.settings.SettingDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Deletes records that are older than the periods in Admin settings (Data retention), and counts what a change of
 * those periods would delete, so the super admin is warned before saving. Visits still open are never deleted.
 */
@Service
public class RetentionService {

    /** How many records of each kind are (or would be) deleted. */
    public record Counts(long visits, long refused, long audit, long rejectedCards, long penalties) {
        public long total() {
            return visits + refused + audit + rejectedCards + penalties;
        }
    }

    private final AccessLogRepository logs;
    private final DeniedAttemptRepository denied;
    private final AuditEntryRepository auditEntries;
    private final PenaltyRepository penalties;
    private final CardService cards;
    private final RuntimeSettings settings;
    private final AuditService audit;
    private final SnapshotService snapshots;
    private final Clock clock;

    public RetentionService(AccessLogRepository logs, DeniedAttemptRepository denied, AuditEntryRepository auditEntries,
                            PenaltyRepository penalties, CardService cards, RuntimeSettings settings,
                            AuditService audit, SnapshotService snapshots, Clock clock) {
        this.logs = logs;
        this.denied = denied;
        this.auditEntries = auditEntries;
        this.penalties = penalties;
        this.cards = cards;
        this.settings = settings;
        this.audit = audit;
        this.snapshots = snapshots;
        this.clock = clock;
    }

    /** Deletes everything older than the periods now in use, and writes one audit line if anything was deleted. */
    @Transactional
    public Counts purge(LocalDateTime now) {
        AppProperties.LogRetention p = settings.retention();
        LocalDateTime visitCutoff = now.minusDays(p.retentionDays());
        // The gate photos of what is about to be deleted; the files are removed after the records.
        java.util.List<String> photos = new java.util.ArrayList<>();
        photos.addAll(logs.entryPhotosOfFinishedBefore(visitCutoff));
        photos.addAll(logs.exitPhotosOfFinishedBefore(visitCutoff));
        photos.addAll(denied.photosBefore(visitCutoff));
        Counts counts = new Counts(
                logs.deleteFinishedBefore(now.minusDays(p.retentionDays())),
                denied.deleteBefore(now.minusDays(p.retentionDays())),
                auditEntries.deleteOld(now.minusDays(p.auditDays())),
                cards.purgeRejectedBefore(now.minusDays(p.rejectedCardDays())),
                penalties.deleteBefore(now.minusDays(p.penaltyDays())));
        photos.forEach(snapshots::delete);
        if (counts.total() > 0) {
            audit.record("RETENTION_CLEANUP", "SYSTEM", null, "Deleted: " + counts.visits() + " visits, "
                    + counts.refused() + " refused attempts, " + counts.audit() + " audit entries, "
                    + counts.rejectedCards() + " rejected cards, " + counts.penalties() + " penalties");
        }
        return counts;
    }

    /** What the next cleanup would delete if the proposed values were saved (nothing is deleted or saved here). */
    @Transactional(readOnly = true)
    public Counts previewProposed(Map<String, String> proposed) {
        AppProperties.LogRetention now = settings.retention();
        int visitsDays = pick("retention.logs-days", proposed, now.retentionDays());
        int auditDays = pick("retention.audit-days", proposed, now.auditDays());
        int cardDays = pick("retention.rejected-cards-days", proposed, now.rejectedCardDays());
        int penaltyDays = pick("retention.penalties-days", proposed, now.penaltyDays());
        LocalDateTime at = LocalDateTime.now(clock);
        return new Counts(
                logs.countFinishedBefore(at.minusDays(visitsDays)),
                denied.countBefore(at.minusDays(visitsDays)),
                auditEntries.countOld(at.minusDays(auditDays)),
                cards.countRejectedBefore(at.minusDays(cardDays)),
                penalties.countBefore(at.minusDays(penaltyDays)));
    }

    private static int pick(String key, Map<String, String> proposed, int current) {
        if (!proposed.containsKey(key)) {
            return current;
        }
        SettingDefinition def = RuntimeSettings.DEFINITIONS.stream().filter(d -> d.key().equals(key)).findFirst().orElseThrow();
        String cleaned = def.clean(proposed.get(key));
        if (cleaned == null) {
            throw ApiException.badRequest("INVALID_SETTING", "Enter a whole number from " + def.min() + " to " + def.max() + ".");
        }
        return Integer.parseInt(cleaned);
    }
}
