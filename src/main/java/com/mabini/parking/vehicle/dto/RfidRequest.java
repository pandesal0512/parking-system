package com.mabini.parking.vehicle.dto;

import jakarta.validation.constraints.Size;

/** The RFID tag to put on a vehicle. Empty removes the tag. */
public record RfidRequest(
        @Size(max = 40, message = "The tag id is too long.")
        String rfidTag) {
}
