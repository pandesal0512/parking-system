package com.mabini.parking.schedule;

import com.mabini.parking.common.enums.CardStatus;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.config.AppProperties;
import com.mabini.parking.reservation.ReservationRepository;
import com.mabini.parking.reservation.ReservationService;
import com.mabini.parking.reservation.dto.AvailabilityResponse;
import com.mabini.parking.common.enums.ReservationStatus;
import com.mabini.parking.schedule.dto.PlanDay;
import com.mabini.parking.schedule.dto.ReserveResult;
import com.mabini.parking.user.User;
import com.mabini.parking.user.UserRepository;
import com.mabini.parking.vehicle.Vehicle;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/**
 * "Reserve my class days". The plan lists the class days in the booking window with what would happen to each one.
 * Reserving takes the days the student kept ticked and books each one on its own, so one full day never blocks the rest.
 *
 * This class is deliberately not transactional: every booking is its own transaction inside ReservationService.
 */
@Service
public class ScheduleService {

    private final ScheduleLookup schedule;
    private final RegistrationCardRepository cards;
    private final ReservationService reservationService;
    private final ReservationRepository reservations;
    private final UserRepository users;
    private final AppProperties props;
    private final Clock clock;

    public ScheduleService(ScheduleLookup schedule, RegistrationCardRepository cards, ReservationService reservationService,
                           ReservationRepository reservations, UserRepository users, AppProperties props, Clock clock) {
        this.schedule = schedule;
        this.cards = cards;
        this.reservationService = reservationService;
        this.reservations = reservations;
        this.users = users;
        this.props = props;
        this.clock = clock;
    }

    /** The class days from today to the end of the booking window, each with its status. */
    public List<PlanDay> plan(Long userId) {
        LocalDateTime now = LocalDateTime.now(clock);
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHORIZED", "Authentication is required."));
        List<ClassMeeting> meetings = requireApprovedSchedule(userId);
        Vehicle vehicle = reservationService.requireReservingAllowed(user, now);

        List<PlanDay> days = new ArrayList<>();
        LocalDate today = now.toLocalDate();
        for (int i = 0; i <= props.reservation().maxDaysAhead(); i++) {
            LocalDate date = today.plusDays(i);
            Slot slot = slotFor(meetings, date, now);
            if (slot != null) {
                days.add(describe(userId, vehicle, date, slot));
            }
        }
        return days;
    }

    /** Books the chosen days. Always answers for every day asked, so the student sees exactly what happened. */
    public List<ReserveResult> reserve(Long userId, List<LocalDate> dates) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<ClassMeeting> meetings = requireApprovedSchedule(userId);

        List<ReserveResult> results = new ArrayList<>();
        for (LocalDate date : new TreeSet<>(dates)) {
            // The times always come from the saved schedule, never from the request.
            Slot slot = slotFor(meetings, date, now);
            if (slot == null) {
                results.add(new ReserveResult(date, false, "NOT_IN_SCHEDULE",
                        "You have no class left on this day within the booking window."));
                continue;
            }
            try {
                reservationService.createFromSchedule(userId, slot.start(), slot.end());
                results.add(new ReserveResult(date, true, null, null));
            } catch (ApiException e) {
                results.add(new ReserveResult(date, false, e.getCode(), e.getMessage()));
            }
        }
        return results;
    }

    /* ------------------------- helpers ------------------------- */

    private List<ClassMeeting> requireApprovedSchedule(Long userId) {
        RegistrationCard card = cards.findByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("NO_CARD", "Upload your registration card first."));
        if (card.getStatus() != CardStatus.APPROVED) {
            throw ApiException.conflict("CARD_NOT_APPROVED",
                    "Your registration card has not been approved yet. You can reserve the class days once the super admin approves it.");
        }
        return schedule.approvedMeetings(userId);
    }

    private record Slot(LocalDateTime start, LocalDateTime end, int classes, List<String> subjects, boolean trimmed) {
    }

    /** The parking window for a class day, or null if there is no class that day or it is over or out of reach. */
    private Slot slotFor(List<ClassMeeting> meetings, LocalDate date, LocalDateTime now) {
        DayWindow window = DayWindow.of(meetings, date.getDayOfWeek());
        if (window == null) {
            return null;
        }
        LocalDateTime start = date.atTime(window.start());
        LocalDateTime end = date.atTime(window.end());
        if (!end.isAfter(now)) {
            return null;                                   // today's classes are already over
        }
        LocalDateTime thisMinute = now.truncatedTo(ChronoUnit.MINUTES);
        if (start.isBefore(thisMinute)) {
            start = thisMinute;                            // classes already started: park from now
        }
        if (start.isAfter(now.plusDays(props.reservation().maxDaysAhead()))) {
            return null;
        }
        int maxMinutes = props.reservation().maxHours() * 60;
        boolean trimmed = false;
        if (Duration.between(start, end).toMinutes() > maxMinutes) {
            end = start.plusMinutes(maxMinutes);
            trimmed = true;
        }
        List<String> subjects = meetings.stream()
                .filter(m -> m.day() == date.getDayOfWeek() && m.code() != null && !m.code().isBlank())
                .sorted(Comparator.comparing(ClassMeeting::start))
                .map(ClassMeeting::code)
                .distinct()
                .toList();
        return new Slot(start, end, window.classes(), subjects, trimmed);
    }

    private PlanDay describe(Long userId, Vehicle vehicle, LocalDate date, Slot slot) {
        PlanDay.Status status;
        String message = null;

        LocalDateTime dayStart = date.atStartOfDay();
        boolean haveOne = reservations.countOverlappingForUser(userId, ReservationStatus.OPEN, slot.start(), slot.end()) > 0
                || reservations.countForUserStartingBetween(userId, ReservationService.COUNTS_TOWARD_DAILY_LIMIT,
                dayStart, dayStart.plusDays(1)) >= props.reservation().maxPerDay();
        if (haveOne) {
            status = PlanDay.Status.ALREADY_RESERVED;
            message = "You already have a reservation for this day.";
        } else {
            try {
                AvailabilityResponse a = reservationService.availability(userId, vehicle.getVehicleType(), slot.start(), slot.end());
                status = a.remaining() > 0 ? PlanDay.Status.AVAILABLE : PlanDay.Status.FULL;
                if (status == PlanDay.Status.FULL) {
                    message = "No space is left for these hours.";
                }
            } catch (ApiException e) {
                // A Sunday, holiday or closed day.
                status = PlanDay.Status.CLOSED;
                message = e.getMessage();
            }
        }
        return new PlanDay(date, slot.start(), slot.end(), slot.classes(), slot.subjects(), status, message, slot.trimmed());
    }
}
