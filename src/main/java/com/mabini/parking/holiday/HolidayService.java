package com.mabini.parking.holiday;

import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.common.enums.ReservationStatus;
import com.mabini.parking.settings.RuntimeSettings;
import com.mabini.parking.reservation.Reservation;
import com.mabini.parking.reservation.ReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class HolidayService {

    private static final DateTimeFormatter FRIENDLY = DateTimeFormatter.ofPattern("MMM d");

    private final HolidayRepository holidays;
    private final ReservationRepository reservations;
    private final RuntimeSettings props;
    private final Clock clock;

    public HolidayService(HolidayRepository holidays, ReservationRepository reservations, RuntimeSettings props, Clock clock) {
        this.holidays = holidays;
        this.reservations = reservations;
        this.props = props;
        this.clock = clock;
    }

    /** Holidays from today on, for the calendar and the admin list. */
    @Transactional(readOnly = true)
    public List<Holiday> upcoming() {
        return holidays.findByDateGreaterThanEqualOrderByDate(LocalDate.now(clock));
    }

    /** Refuses a reservation window that touches a holiday (a window that runs past midnight covers two days). */
    @Transactional(readOnly = true)
    public void requireNoHoliday(LocalDateTime start, LocalDateTime end) {
        LocalDate lastDay = end.minusNanos(1).toLocalDate();
        if (props.reservation().closedOnSundays()) {
            for (LocalDate day = start.toLocalDate(); !day.isAfter(lastDay); day = day.plusDays(1)) {
                if (day.getDayOfWeek() == DayOfWeek.SUNDAY) {
                    throw ApiException.badRequest("SUNDAY", "Parking cannot be reserved on Sundays (no classes).");
                }
            }
        }
        if (!props.reservation().blockHolidays()) return;
        List<Holiday> hit = holidays.findByDateBetweenOrderByDate(start.toLocalDate(), lastDay);
        if (!hit.isEmpty()) {
            Holiday h = hit.get(0);
            throw ApiException.badRequest("HOLIDAY",
                    "Parking cannot be reserved on " + h.getDate().format(FRIENDLY) + " (" + h.getName() + ").");
        }
    }

    /** What adding a closed day did: the day itself, and how many reservations were cancelled because of it. */
    public record Added(Holiday holiday, int cancelledReservations) {
    }

    /**
     * Closes a day (or renames it). With cancelExisting, reservations already made for that day are cancelled,
     * with the reason shown to their owners. A cancelled reservation is never a no-show, so nobody is penalised.
     */
    @Transactional
    public Added add(LocalDate date, String name, boolean cancelExisting) {
        String clean = name.trim();
        Holiday h = holidays.findById(date).orElse(null);
        if (h == null) {
            h = new Holiday(date, clean);
        } else {
            h.setName(clean);
        }
        h = holidays.save(h);

        int cancelled = 0;
        if (cancelExisting) {
            LocalDateTime from = date.atStartOfDay();
            LocalDateTime to = date.plusDays(1).atStartOfDay();
            LocalDateTime now = LocalDateTime.now(clock);
            for (ReservationStatus status : List.of(ReservationStatus.ACTIVE, ReservationStatus.PENDING)) {
                for (Reservation r : reservations.findInWindowByStatus(from, to, status)) {
                    r.setStatus(ReservationStatus.CANCELLED);
                    r.setCancelledAt(now);
                    r.setReviewNote("Parking is closed on " + date.format(FRIENDLY) + " (" + clean + ").");
                    cancelled++;
                }
            }
        }
        return new Added(h, cancelled);
    }

    @Transactional
    public void remove(LocalDate date) {
        if (!holidays.existsById(date)) {
            throw ApiException.notFound("HOLIDAY_NOT_FOUND", "That date is not on the holiday list.");
        }
        holidays.deleteById(date);
    }
}
