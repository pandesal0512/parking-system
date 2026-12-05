package com.mabini.parking.settings;

/** One setting as the Admin settings page shows it. */
public record SettingView(String key, String group, String kind, int min, int max, String value, String defaultValue, boolean changed) {
}
