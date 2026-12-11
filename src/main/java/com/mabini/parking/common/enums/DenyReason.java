package com.mabini.parking.common.enums;

/** Why the gate refused a vehicle. Stored with every denied attempt. */
public enum DenyReason {
    UNREGISTERED,
    VEHICLE_NOT_APPROVED,
    ACCOUNT_DISABLED,
    ACCOUNT_SUSPENDED,
    ALREADY_INSIDE,
    NO_RESERVATION,
    LOT_FULL,
    /** No longer produced (the gate no longer needs both plate and tag). Kept so older log rows still load. */
    INCOMPLETE_ID,
    /** An RFID card was tapped again too soon after its last in or out. Not written to the refused list. */
    COOLDOWN,
    UNKNOWN_TAG,
    TAG_MISMATCH
}
