package com.mabini.parking.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(

        @NotBlank(message = "Current password is required.")
        @Size(max = 72, message = "Current password is too long.")
        String currentPassword,

        @NotBlank(message = "New password is required.")
        @Size(min = 10, max = 72, message = "New password must be 10-72 characters.")
        String newPassword) {
}
