package com.mabini.parking.schedule.dto;

import com.mabini.parking.schedule.ClassMeeting;

import java.time.DayOfWeek;
import java.time.LocalTime;

public record MeetingView(DayOfWeek day, LocalTime start, LocalTime end, String code, String title) {

    public static MeetingView from(ClassMeeting m) {
        return new MeetingView(m.day(), m.start(), m.end(), m.code(), m.title());
    }
}
