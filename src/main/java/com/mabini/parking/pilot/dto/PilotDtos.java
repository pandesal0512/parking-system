package com.mabini.parking.pilot.dto;

import com.mabini.parking.pilot.PilotScan;

import java.time.LocalDateTime;

/** The response shapes of the pilot test. */
public final class PilotDtos {

    private PilotDtos() {
    }

    public record CorrectRequest(
            @jakarta.validation.constraints.NotBlank(message = "Enter the plate or card number.")
            @jakarta.validation.constraints.Size(max = 40, message = "That is too long.")
            String identifier) {
    }

    public record Status(boolean on, long scans) {
    }

    public record Summary(long scans, long entries, long exits, long registered, long notRegistered,
                          long byCamera, long byRfid, long differentVehicles) {
    }

    public record Row(Long id, LocalDateTime when, String direction, String readBy, String identifier,
                      boolean registered, String photo) {
        public static Row from(PilotScan s) {
            return new Row(s.getId(), s.getScannedAt(), s.getDirection(), s.getReadBy(), s.getIdentifier(),
                    s.isRegistered(), s.getPhoto());
        }
    }
}
