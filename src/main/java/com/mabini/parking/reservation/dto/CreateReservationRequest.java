package com.mabini.parking.reservation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * A reservation request holds the time window and, for a student's reservation outside their class schedule,
 * the reason. The vehicle is the user's own registered vehicle (taken from the login), so nobody can book
 * for someone else's plate.
 */
public record CreateReservationRequest(

        @NotNull(message = "Start time is required.")
        LocalDateTime start,

        @NotNull(message = "End time is required.")
        LocalDateTime end,

        @Size(max = 255, message = "The reason must be at most 255 characters.")
        String reason) {
}
