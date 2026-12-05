package com.mabini.parking.settings;

import jakarta.validation.constraints.NotEmpty;

import java.util.Map;

/** The settings to change: key to new value, for example {"reservation.max-hours": "8"}. */
public record SettingsRequest(@NotEmpty(message = "Nothing to save.") Map<String, String> values) {
}
