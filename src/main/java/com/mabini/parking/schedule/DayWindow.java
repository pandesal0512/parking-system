package com.mabini.parking.schedule;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

/**
 * The parking window for one weekday: from the start of the first class to the end of the last one.
 * A user has only one reservation per day, so a day with several classes becomes one window.
 */
public record DayWindow(DayOfWeek day, LocalTime start, LocalTime end, int classes) {

    /** The window for this weekday, or null when there is no class on that day. */
    public static DayWindow of(List<ClassMeeting> meetings, DayOfWeek day) {
        LocalTime start = null;
        LocalTime end = null;
        int count = 0;
        for (ClassMeeting m : meetings) {
            if (m.day() != day) continue;
            count++;
            if (start == null || m.start().isBefore(start)) start = m.start();
            if (end == null || m.end().isAfter(end)) end = m.end();
        }
        return count == 0 ? null : new DayWindow(day, start, end, count);
    }
}
