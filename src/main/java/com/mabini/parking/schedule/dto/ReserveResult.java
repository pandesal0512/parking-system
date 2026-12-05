package com.mabini.parking.schedule.dto;

import java.time.LocalDate;

/** What happened to one day. A day that could not be reserved says why, and does not stop the other days. */
public record ReserveResult(LocalDate date, boolean reserved, String code, String message) {
}
