package com.mabini.parking.schedule.dto;

import com.mabini.parking.common.enums.CardStatus;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A registration card as the owner and the super admin see it. studentNumberMatches compares the number on the
 * card with the School ID on the account: null when either is missing, so the super admin knows what to check.
 */
public record CardResponse(
        Long id,
        CardStatus status,
        LocalDateTime uploadedAt,
        LocalDateTime reviewedAt,
        String reviewNote,
        String ownerName,
        String ownerUsername,
        String ownerSchoolId,
        String studentNumber,
        String studentName,
        String course,
        String yearLevel,
        String block,
        String schoolYearTerm,
        String portalUrl,
        Boolean studentNumberMatches,
        boolean autoReserve,
        List<MeetingView> meetings) {
}
