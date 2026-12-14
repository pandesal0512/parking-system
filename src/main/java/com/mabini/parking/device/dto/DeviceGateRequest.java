package com.mabini.parking.device.dto;

import com.mabini.parking.common.enums.Direction;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * What the gate hardware sends when it has read a plate.
 * direction is fixed by where a camera is mounted (IN at the entrance, OUT at the exit). The RFID reader sends none.
 */
public record DeviceGateRequest(

        @NotBlank(message = "deviceId is required.")
        @Pattern(regexp = "^[A-Za-z0-9._-]{1,40}$",
                message = "deviceId may contain letters, numbers, dot, underscore and dash (max 40).")
        String deviceId,

        /** The plate the camera read. Optional, but the plate or the tag must be present. */
        @Size(max = 30, message = "Plate number is too long.")
        String identifier,

        /** The RFID tag the reader read (hex). Optional. */
        @Size(max = 40, message = "The tag id is too long.")
        String rfidTag,

        /** IN or OUT for a camera lane. Leave it out for the RFID reader: the server then decides (inside = OUT, else IN). */
        Direction direction,

        /** A photo from the gate camera: a JPEG as base64 (up to about 400 KB). Optional. */
        @Size(max = 600_000, message = "The photo is too big.")
        String photo,

        /** BOTH when the photo holds the IN lane on the left and the OUT lane on the right (RFID taps). Optional. */
        @Size(max = 10, message = "Photo layout is too long.")
        String photoLayout,

        /** Only for a scan that waited in the gate computer's queue: when it was really read. Field test only. */
        java.time.LocalDateTime scannedAt,

        /** Only for a queued scan: its unique id, so a retry is never recorded twice. */
        @Size(max = 40, message = "The scan id is too long.")
        @Pattern(regexp = "^[A-Za-z0-9._-]*$", message = "The scan id has characters that are not allowed.")
        String clientScanId) {
}
