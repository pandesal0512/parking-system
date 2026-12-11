package com.mabini.parking.settings;

/** One setting the super admin can change: its key, what kind of value it is, and the range allowed. */
public record SettingDefinition(String key, String group, Kind kind, int min, int max) {

    public enum Kind { NUMBER, SWITCH }

    static SettingDefinition number(String key, String group, int min, int max) {
        return new SettingDefinition(key, group, Kind.NUMBER, min, max);
    }

    static SettingDefinition toggle(String key, String group) {
        return new SettingDefinition(key, group, Kind.SWITCH, 0, 1);
    }

    /** The cleaned value ("true"/"false" or a whole number), or null when it is not allowed. */
    public String clean(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim().toLowerCase();
        if (kind == Kind.SWITCH) {
            return text.equals("true") || text.equals("false") ? text : null;
        }
        if (!text.matches("\\d{1,6}")) {
            return null;
        }
        int number = Integer.parseInt(text);
        return number >= min && number <= max ? String.valueOf(number) : null;
    }
}
