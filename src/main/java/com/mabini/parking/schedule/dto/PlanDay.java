package com.mabini.parking.schedule.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * One class day the student could reserve. start and end are the parking window (first class start to last class end;
 * today's window starts now if the classes already began; capped at the longest reservation allowed).
 */
public record PlanDay(
        LocalDate date,
        LocalDateTime start,
        LocalDateTime end,
        int classes,
        List<String> subjects,
        Status status,
        String message,
        boolean trimmed) {

    public enum Status {
        /** There is a space and nothing in the way. */
        AVAILABLE,
        /** The student already has a reservation that day. */
        ALREADY_RESERVED,
        /** No space is left in that window. */
        FULL,
        /** A Sunday, holiday or closed day. */
        CLOSED
    }
}
