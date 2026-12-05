package com.mabini.parking.schedule;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Plain unit test (no Spring, no PDF): the card text is the same shape as a real registration card, with made-up people. */
class RegistrationCardParserTest {

    /** The card as the PDF's text layer shows it: columns lined up with spaces. */
    private static final String SPACED = """
            Registration Card                                          https://portal.example.edu/fee/registration_card/0000-1111

                                                                                                                  Registration Card
                                 Example Colleges, Inc.

                     Student Number : 100200                      School Year / Term : 2026-2027 1st
                                                                  Enrollment Date : July 28, 2026, 9:47 a.m.
                     Name : Dela Cruz, Juan P.                    Course : Bachelor of Science in Computer Science
                     LRN Number : 111111111111                    Major / Strand : None
                     Contact # : 09000000000                      Minor / Specialization : None
                     Name of Guardian : Maria                     Year / Grade : III
                     Guardian Contact # : 09000000001             Block : B

                      Code                Title                                                  Units / Hours           Meeting

                      AL 102              Automata Theory and Formal Languages                   3                       04:00 PM - 07:00 PM | Sa ABb 105b

                      AR 101              Architecture and Organization                          3                       11:30 AM - 01:00 PM | Fr.Sa ABb 106

                      CC 106              Application Development and Emerging Technologies      3                       01:00 PM - 02:30 PM | Mo.We CB 103a

                      CS Elective 2       Graphics and Visual Computing 2 (Computer Animation)   3                       02:30 PM - 04:00 PM | Mo.We CB 103a

                      GEC 12              Entrepreneurial Mind                                   3                       04:00 PM - 05:30 PM | Mo.We CB 103a

                      HCI 101             Human Computer Interaction                             1                       04:00 PM - 05:00 PM | Fr ABc 110a

                      IAS 101             Information Assurance and Security                     2                       03:00 PM - 04:00 PM | Fr.Sa ABc 110a

                     Total Units / Hours : 18                                          Assessment
                                                                                       Course Fee :        377.69
                                                                                       Total:              13839.63
            """;

    private static ClassMeeting find(List<ClassMeeting> all, String code, DayOfWeek day) {
        return all.stream().filter(m -> m.code().equals(code) && m.day() == day).findFirst().orElse(null);
    }

    @Test
    void readsTheStudentDetails() {
        ParsedCard card = RegistrationCardParser.parse(SPACED);

        assertEquals("100200", card.studentNumber());
        assertEquals("Dela Cruz, Juan P.", card.studentName());       // not "Name of Guardian"
        assertEquals("Bachelor of Science in Computer Science", card.course());
        assertEquals("III", card.yearLevel());
        assertEquals("B", card.block());
        assertEquals("2026-2027 1st", card.schoolYearTerm());
        assertEquals("https://portal.example.edu/fee/registration_card/0000-1111", card.portalUrl());
    }

    @Test
    void everyDayOfEverySubjectBecomesOneMeeting() {
        List<ClassMeeting> meetings = RegistrationCardParser.parse(SPACED).meetings();

        // 7 subjects: Sa, Fr.Sa, Mo.We, Mo.We, Mo.We, Fr, Fr.Sa  ->  1 + 2 + 2 + 2 + 2 + 1 + 2 = 12
        assertEquals(12, meetings.size());

        ClassMeeting al = find(meetings, "AL 102", DayOfWeek.SATURDAY);
        assertNotNull(al);
        assertEquals(LocalTime.of(16, 0), al.start());
        assertEquals(LocalTime.of(19, 0), al.end());
        assertEquals("Automata Theory and Formal Languages", al.title());

        // AM and PM: 11:30 AM to 01:00 PM is 11:30 to 13:00, and 12-hour clock edges are right.
        ClassMeeting ar = find(meetings, "AR 101", DayOfWeek.FRIDAY);
        assertEquals(LocalTime.of(11, 30), ar.start());
        assertEquals(LocalTime.of(13, 0), ar.end());
        assertNotNull(find(meetings, "AR 101", DayOfWeek.SATURDAY));

        // "Mo.We" is two days.
        assertNotNull(find(meetings, "CC 106", DayOfWeek.MONDAY));
        assertNotNull(find(meetings, "CC 106", DayOfWeek.WEDNESDAY));
        assertNull(find(meetings, "CC 106", DayOfWeek.FRIDAY));

        // The code can be more than two words, and the title is not mixed up with it.
        ClassMeeting elective = find(meetings, "CS Elective 2", DayOfWeek.MONDAY);
        assertNotNull(elective);
        assertEquals("Graphics and Visual Computing 2 (Computer Animation)", elective.title());
    }

    @Test
    void theFeeTableIsNotReadAsClasses() {
        // Only lines with a time range AND day codes count, so "Course Fee : 377.69" and the rest are ignored.
        assertEquals(12, RegistrationCardParser.parse(SPACED).meetings().size());
    }

    @Test
    void sameResultWhenTheTextComesOutWithSingleSpaces() {
        // A different PDF reader may squeeze the spaces between columns.
        String squeezed = SPACED.replaceAll(" {2,}", " ");
        ParsedCard card = RegistrationCardParser.parse(squeezed);

        assertEquals("Dela Cruz, Juan P.", card.studentName());
        assertEquals("100200", card.studentNumber());
        assertEquals(12, card.meetings().size());
        assertEquals("CS Elective 2", find(card.meetings(), "CS Elective 2", DayOfWeek.WEDNESDAY).code());
    }

    @Test
    void aClassDayIsOneWindowFromTheFirstClassToTheLast() {
        List<ClassMeeting> meetings = RegistrationCardParser.parse(SPACED).meetings();

        // Monday: 1:00-2:30, 2:30-4:00 and 4:00-5:30 -> 1:00 to 5:30 PM.
        DayWindow monday = DayWindow.of(meetings, DayOfWeek.MONDAY);
        assertEquals(LocalTime.of(13, 0), monday.start());
        assertEquals(LocalTime.of(17, 30), monday.end());
        assertEquals(3, monday.classes());

        // Friday has a gap (AR 101 ends 1:00, IAS starts 3:00): still one window, 11:30 AM to 5:00 PM.
        DayWindow friday = DayWindow.of(meetings, DayOfWeek.FRIDAY);
        assertEquals(LocalTime.of(11, 30), friday.start());
        assertEquals(LocalTime.of(17, 0), friday.end());

        // Saturday ends with the 4-7 PM lab.
        assertEquals(LocalTime.of(19, 0), DayWindow.of(meetings, DayOfWeek.SATURDAY).end());

        // No class on Tuesday, Thursday or Sunday.
        assertNull(DayWindow.of(meetings, DayOfWeek.TUESDAY));
        assertNull(DayWindow.of(meetings, DayOfWeek.THURSDAY));
        assertNull(DayWindow.of(meetings, DayOfWeek.SUNDAY));
    }

    @Test
    void noonAndMidnightAreRead() {
        String text = "Registration Card\nXX 100 Noon Class 3 12:00 PM - 12:30 PM | Tu\nXX 101 Morning 3 12:00 AM - 01:00 AM | Th\n";
        List<ClassMeeting> meetings = RegistrationCardParser.parse(text).meetings();

        assertEquals(LocalTime.of(12, 0), find(meetings, "XX 100", DayOfWeek.TUESDAY).start());
        assertEquals(LocalTime.of(12, 30), find(meetings, "XX 100", DayOfWeek.TUESDAY).end());
        assertEquals(LocalTime.of(0, 0), find(meetings, "XX 101", DayOfWeek.THURSDAY).start());
    }

    @Test
    void aTimeRangeThatEndsBeforeItStartsIsIgnored() {
        String text = "Registration Card\nXX 100 Backwards 3 05:00 PM - 04:00 PM | Mo\n";
        assertTrue(RegistrationCardParser.parse(text).meetings().isEmpty());
    }

    @Test
    void textThatIsNotACardGivesNoClasses() {
        assertTrue(RegistrationCardParser.parse("").meetings().isEmpty());
        assertTrue(RegistrationCardParser.parse(null).meetings().isEmpty());
        assertTrue(RegistrationCardParser.parse("Lunch at 12:00 PM - 01:00 PM, see you.").meetings().isEmpty());
        assertFalse(RegistrationCardParser.looksLikeRegistrationCard("Some other document"));
        assertTrue(RegistrationCardParser.looksLikeRegistrationCard(SPACED));
    }
}
