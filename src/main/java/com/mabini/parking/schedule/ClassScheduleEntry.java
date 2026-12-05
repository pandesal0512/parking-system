package com.mabini.parking.schedule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.DayOfWeek;
import java.time.LocalTime;

/** One class meeting on one weekday, saved from a registration card. */
@Entity
@Table(name = "class_schedule_entries")
public class ClassScheduleEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "card_id", nullable = false)
    private RegistrationCard card;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private DayOfWeek dayOfWeek;

    @Column(nullable = false)
    private LocalTime startTime;

    @Column(nullable = false)
    private LocalTime endTime;

    @Column(length = 40)
    private String subjectCode;

    @Column(length = 200)
    private String title;

    public static ClassScheduleEntry from(RegistrationCard card, ClassMeeting m) {
        ClassScheduleEntry e = new ClassScheduleEntry();
        e.card = card;
        e.dayOfWeek = m.day();
        e.startTime = m.start();
        e.endTime = m.end();
        e.subjectCode = m.code() == null || m.code().isBlank() ? null : cut(m.code(), 40);
        e.title = m.title() == null || m.title().isBlank() ? null : cut(m.title(), 200);
        return e;
    }

    public ClassMeeting toMeeting() {
        return new ClassMeeting(subjectCode == null ? "" : subjectCode, title == null ? "" : title,
                dayOfWeek, startTime, endTime);
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    public Long getId() { return id; }
    public RegistrationCard getCard() { return card; }
    public DayOfWeek getDayOfWeek() { return dayOfWeek; }
    public LocalTime getStartTime() { return startTime; }
    public LocalTime getEndTime() { return endTime; }
    public String getSubjectCode() { return subjectCode; }
    public String getTitle() { return title; }
}
