package com.mabini.parking.schedule;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Keeps booking class days as the days roll into the booking window, and retries days that could not be booked
 * earlier (vehicle approved later, a space freed up). Turn off with app.schedule.job-enabled=false.
 */
@Component
@ConditionalOnProperty(name = "app.schedule.job-enabled", havingValue = "true", matchIfMissing = true)
public class AutoReserveJob {

    private static final Logger log = LoggerFactory.getLogger(AutoReserveJob.class);

    private final ScheduleService scheduleService;

    public AutoReserveJob(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @Scheduled(initialDelayString = "${app.schedule.check-minutes:30}",
            fixedDelayString = "${app.schedule.check-minutes:30}", timeUnit = TimeUnit.MINUTES)
    public void run() {
        try {
            int booked = scheduleService.autoReserveAll();
            if (booked > 0) {
                log.info("Automatic reservations: {} class day(s) booked.", booked);
            }
        } catch (RuntimeException e) {
            // Never let one failure stop the timer.
            log.error("Automatic reservation run failed", e);
        }
    }
}
