package com.mabini.parking.schedule;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the text of a Mabini Colleges registration card (the PDF printed from the student portal).
 *
 * Plain Java with no Spring or PDF code, so it can be tested with ordinary text. It never trusts the layout:
 * it does not depend on columns lining up, or on how many spaces there are between words.
 *
 * A subject line on the card looks like this (the columns can run together in extracted text):
 *   AL 102   Automata Theory and Formal Languages   3   04:00 PM - 07:00 PM | Sa ABb 105b
 *   CC 106   Application Development ...            3   01:00 PM - 02:30 PM | Mo.We CB 103a
 * so every line that holds a time range and day codes becomes one meeting per day.
 */
public final class RegistrationCardParser {

    private static final String DAY = "(?:Mon(?:day)?|Mo|Tues?(?:day)?|Tu|Wed(?:nesday)?|We|Thu(?:rs?(?:day)?)?|Th"
            + "|Fri(?:day)?|Fr|Sat(?:urday)?|Sa|Sun(?:day)?|Su)(?![A-Za-z])";
    private static final String DAYS = "(" + DAY + "(?:[\\s.,/&+-]*" + DAY + ")*)";
    private static final String TIME = "(\\d{1,2})\\s*:\\s*(\\d{2})\\s*([AaPp])\\.?\\s*[Mm]\\.?";
    private static final String RANGE = TIME + "\\s*(?:-|\u2013|\u2014|to)\\s*" + TIME;

    /** "04:00 PM - 07:00 PM | Sa ABb 105b": the time first, then the days. This is the card's own layout. */
    private static final Pattern TIME_THEN_DAYS = Pattern.compile(RANGE + "\\s*[|:,;-]?\\s*" + DAYS);
    /** "Sa 04:00 PM - 07:00 PM": the days first, as the portal's subject list shows them. */
    private static final Pattern DAYS_THEN_TIME = Pattern.compile("(?<![A-Za-z])" + DAYS + "\\s*[|:,;-]?\\s*" + RANGE);
    private static final Pattern DAY_TOKEN = Pattern.compile(DAY);

    private static final Pattern CODE = Pattern.compile("^([A-Z]{2,6}(?:\\s+Elective)?\\s+\\d{1,4}[A-Za-z]?)\\b\\s*(.*)$");
    private static final Pattern TRAILING_UNITS = Pattern.compile("^(.*?)\\s+(\\d{1,2}(?:\\.\\d+)?)$");

    /** The labels in the header block of the card, longest first so "Name of Guardian" is not read as "Name". */
    private static final Pattern LABEL = Pattern.compile("\\b(Student Number|School Year\\s*/\\s*Term|Enrollment Date"
            + "|Name of Guardian|Guardian Contact\\s*#|LRN Number|Contact\\s*#|Major\\s*/\\s*Strand"
            + "|Minor\\s*/\\s*Specialization|Year\\s*/\\s*Grade|Course|Block|Name)\\s*:");
    private static final Pattern TABLE_HEADER = Pattern.compile("(?m)^\\s*Code\\s+Title\\b");
    private static final Pattern PORTAL_URL = Pattern.compile("https?://[^\\s\"<>]*registration_card[^\\s\"<>]*");

    private RegistrationCardParser() {
    }

    public static ParsedCard parse(String text) {
        String clean = text == null ? "" : text.replace('\u00A0', ' ').replace("\r", "");
        Map<String, String> header = readHeader(clean);
        Matcher url = PORTAL_URL.matcher(clean);
        return new ParsedCard(
                header.get("Student Number"),
                header.get("Name"),
                header.get("Course"),
                header.get("Year / Grade"),
                header.get("Block"),
                header.get("School Year / Term"),
                url.find() ? url.group() : null,
                readMeetings(clean));
    }

    /** True when the text is from a registration card, not just any PDF that happens to contain a time. */
    public static boolean looksLikeRegistrationCard(String text) {
        return text != null && text.toLowerCase(Locale.ROOT).contains("registration card");
    }

    /* ------------------------- header ------------------------- */

    private static Map<String, String> readHeader(String text) {
        Matcher table = TABLE_HEADER.matcher(text);
        String area = table.find() ? text.substring(0, table.start()) : text;

        Map<String, String> found = new LinkedHashMap<>();
        Matcher m = LABEL.matcher(area);
        List<int[]> spans = new ArrayList<>();      // label start, label end
        List<String> names = new ArrayList<>();
        while (m.find()) {
            spans.add(new int[]{m.start(), m.end()});
            names.add(m.group(1).replaceAll("\\s*/\\s*", " / ").replaceAll("\\s*#", " #").replaceAll("\\s+", " "));
        }
        for (int i = 0; i < spans.size(); i++) {
            int from = spans.get(i)[1];
            int to = (i + 1 < spans.size()) ? spans.get(i + 1)[0] : area.length();
            String value = area.substring(from, to);
            int lineBreak = value.indexOf('\n');
            if (lineBreak >= 0) value = value.substring(0, lineBreak);
            value = value.split("\\s{3,}")[0].trim();       // a wide gap is the next column
            if (!value.isEmpty()) found.putIfAbsent(names.get(i), value);
        }
        return found;
    }

    /* ------------------------- subjects ------------------------- */

    private static List<ClassMeeting> readMeetings(String text) {
        Set<ClassMeeting> meetings = new LinkedHashSet<>();
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;

            Matcher m = TIME_THEN_DAYS.matcher(line);
            int prefixEnd;
            LocalTime start;
            LocalTime end;
            String days;
            if (m.find()) {
                prefixEnd = m.start();
                start = time(m.group(1), m.group(2), m.group(3));
                end = time(m.group(4), m.group(5), m.group(6));
                days = m.group(7);
            } else {
                m = DAYS_THEN_TIME.matcher(line);
                if (!m.find()) continue;
                prefixEnd = m.start();
                days = m.group(1);
                start = time(m.group(2), m.group(3), m.group(4));
                end = time(m.group(5), m.group(6), m.group(7));
            }
            if (start == null || end == null || !end.isAfter(start)) continue;

            String[] label = codeAndTitle(line.substring(0, prefixEnd));
            Matcher d = DAY_TOKEN.matcher(days);
            while (d.find()) {
                meetings.add(new ClassMeeting(label[0], label[1], dayOf(d.group()), start, end));
            }
        }
        return new ArrayList<>(meetings);
    }

    /** Best effort only: the label is for people to read, parking never depends on it. */
    private static String[] codeAndTitle(String prefix) {
        String p = prefix.trim();
        Matcher units = TRAILING_UNITS.matcher(p);
        if (units.matches()) p = units.group(1).trim();
        Matcher code = CODE.matcher(p);
        if (code.matches()) return new String[]{code.group(1).replaceAll("\\s+", " "), code.group(2).trim()};
        return new String[]{"", p};
    }

    private static LocalTime time(String hour, String minute, String ampm) {
        int h = Integer.parseInt(hour);
        int min = Integer.parseInt(minute);
        if (h < 1 || h > 12 || min > 59) return null;
        boolean pm = Character.toUpperCase(ampm.charAt(0)) == 'P';
        return LocalTime.of(h % 12 + (pm ? 12 : 0), min);
    }

    private static DayOfWeek dayOf(String token) {
        return switch (token.substring(0, 2).toLowerCase(Locale.ROOT)) {
            case "mo" -> DayOfWeek.MONDAY;
            case "tu" -> DayOfWeek.TUESDAY;
            case "we" -> DayOfWeek.WEDNESDAY;
            case "th" -> DayOfWeek.THURSDAY;
            case "fr" -> DayOfWeek.FRIDAY;
            case "sa" -> DayOfWeek.SATURDAY;
            default -> DayOfWeek.SUNDAY;
        };
    }
}
