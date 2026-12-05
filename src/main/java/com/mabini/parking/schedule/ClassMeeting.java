package com.mabini.parking.schedule;

import java.time.DayOfWeek;
import java.time.LocalTime;

/** One class meeting on one weekday, as printed on the registration card. */
public record ClassMeeting(String code, String title, DayOfWeek day, LocalTime start, LocalTime end) {
}
