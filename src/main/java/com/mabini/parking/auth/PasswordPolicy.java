package com.mabini.parking.auth;

import java.util.Locale;
import java.util.Set;

/**
 * The rule for every password people choose: at least 10 characters, with letters and numbers, and not one of
 * the most common passwords. Returns a message for the first problem, or null when the password is fine.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 72;

    private static final Set<String> COMMON = Set.of(
            "password1", "password12", "passw0rd1", "qwerty123", "qwerty12345", "iloveyou1",
            "admin12345", "admin123456", "welcome123", "letmein123", "parking123", "mabini2026",
            "abc1234567", "1234567890", "12345678910", "1111111111", "0000000000");

    private PasswordPolicy() {
    }

    public static String problem(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            return "Use at least " + MIN_LENGTH + " characters.";
        }
        if (password.length() > MAX_LENGTH) {
            return "Use at most " + MAX_LENGTH + " characters.";
        }
        if (!password.matches(".*[A-Za-z].*") || !password.matches(".*[0-9].*")) {
            return "Use both letters and numbers.";
        }
        if (COMMON.contains(password.toLowerCase(Locale.ROOT))) {
            return "That password is too common. Choose another.";
        }
        return null;
    }
}
