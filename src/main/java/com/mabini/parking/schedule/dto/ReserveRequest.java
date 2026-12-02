package com.mabini.parking.schedule.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** The class days the student kept ticked. Only the dates travel: the times always come from the approved schedule. */
public record ReserveRequest(

        @NotEmpty(message = "Choose at least one day.")
        @Size(max = 14, message = "Too many days.")
        List<LocalDate> dates) {
}
