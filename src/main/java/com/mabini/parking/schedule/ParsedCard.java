package com.mabini.parking.schedule;

import java.util.List;

/**
 * What was read from a registration card. Every text field can be null when the card did not show it.
 * Only the schedule is needed for parking; the rest is shown to the super admin for checking.
 */
public record ParsedCard(
        String studentNumber,
        String studentName,
        String course,
        String yearLevel,
        String block,
        String schoolYearTerm,
        String portalUrl,
        List<ClassMeeting> meetings) {
}
