package com.mabini.parking.common.enums;

/** Where a reservation came from. */
public enum ReservationSource {
    /** Made on the calendar, one day or a few days at a time. */
    MANUAL,
    /** Reserved from the student's approved class schedule (registration card). */
    SCHEDULE
}
