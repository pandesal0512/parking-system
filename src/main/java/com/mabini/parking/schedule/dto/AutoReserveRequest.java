package com.mabini.parking.schedule.dto;

import jakarta.validation.constraints.NotNull;

/** Turn the automatic booking of class days on or off. */
public record AutoReserveRequest(@NotNull(message = "Say whether automatic reservation should be on or off.") Boolean enabled) {
}
