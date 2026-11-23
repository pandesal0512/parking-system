package com.mabini.parking.common;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Plate numbers are written many ways ("abc 1234", "ABC-1234"). We store and compare
 * them in ONE form: uppercase, no spaces, no dashes.
 */
public final class Identifiers {

    private static final Pattern VALID = Pattern.compile("^[A-Z0-9]{2,12}$");
    private static final Pattern TAG = Pattern.compile("^[0-9A-F]{4,32}$");

    private Identifiers() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    /**
     * An RFID tag id is written many ways too ("04:a3:b2:c1", "04 A3 B2 C1"). Stored as uppercase hex with no separators.
     */
    public static String normalizeTag(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s:-]", "");
    }

    public static boolean isValidTag(String normalizedTag) {
        return normalizedTag != null && TAG.matcher(normalizedTag).matches();
    }

    public static boolean isValid(String normalized) {
        return normalized != null && VALID.matcher(normalized).matches();
    }
}
