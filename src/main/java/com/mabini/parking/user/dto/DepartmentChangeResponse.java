package com.mabini.parking.user.dto;

import com.mabini.parking.common.enums.Department;
import com.mabini.parking.common.enums.DepartmentRequestStatus;
import com.mabini.parking.user.DepartmentChangeRequest;

import java.time.LocalDateTime;

public record DepartmentChangeResponse(
        Long id,
        String username,
        String fullName,
        Department currentDepartment,
        Department requestedDepartment,
        DepartmentRequestStatus status,
        LocalDateTime createdAt,
        LocalDateTime reviewedAt,
        String reviewNote) {

    public static DepartmentChangeResponse from(DepartmentChangeRequest r) {
        return new DepartmentChangeResponse(
                r.getId(),
                r.getUser().getUsername(),
                r.getUser().getFullName(),
                r.getUser().getDepartment(),
                r.getRequestedDepartment(),
                r.getStatus(),
                r.getCreatedAt(),
                r.getReviewedAt(),
                r.getReviewNote());
    }
}
