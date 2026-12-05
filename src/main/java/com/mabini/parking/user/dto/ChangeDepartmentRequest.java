package com.mabini.parking.user.dto;

import com.mabini.parking.common.enums.Department;
import jakarta.validation.constraints.NotNull;

/** A student's course or a faculty member's department. */
public record ChangeDepartmentRequest(
        @NotNull(message = "Choose a course or department.") Department department) {
}
