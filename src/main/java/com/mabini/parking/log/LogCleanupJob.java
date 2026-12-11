package com.mabini.parking.log;

import com.mabini.parking.retention.RetentionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * The nightly cleanup (03:00). It deletes what is older than the periods in Admin settings > Data retention:
 * finished visits and refused attempts, the audit trail, rejected registration cards and penalty records.
 * Visits that are still open (vehicle inside) are never deleted.
 */
@Component
@ConditionalOnProperty(name = "app.logs.cleanup-enabled", havingValue = "true", matchIfMissing = true)
public class LogCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(LogCleanupJob.class);

    private final RetentionService retention;
    private final Clock clock;

    public LogCleanupJob(RetentionService retention, Clock clock) {
        this.retention = retention;
        this.clock = clock;
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Manila")
    public void run() {
        RetentionService.Counts counts = retention.purge(LocalDateTime.now(clock));
        if (counts.total() > 0) {
            log.info("Retention cleanup removed {}.", counts);
        }
    }
}
