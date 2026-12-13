package com.mabini.parking.gate;

import com.mabini.parking.capacity.AreaResolver;
import com.mabini.parking.capacity.ParkingCapacity;
import com.mabini.parking.capacity.ParkingCapacityRepository;
import com.mabini.parking.common.Identifiers;
import com.mabini.parking.common.enums.DenyReason;
import com.mabini.parking.common.enums.Direction;
import com.mabini.parking.common.enums.ParkingArea;
import com.mabini.parking.common.enums.ReservationStatus;
import com.mabini.parking.common.enums.VehicleStatus;
import com.mabini.parking.common.enums.VehicleType;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.settings.RuntimeSettings;
import com.mabini.parking.gate.dto.GateRequest;
import com.mabini.parking.gate.dto.GateResult;
import com.mabini.parking.gate.dto.OverrideRequest;
import com.mabini.parking.gate.dto.VisitorRequest;
import com.mabini.parking.log.AccessLog;
import com.mabini.parking.log.AccessLogRepository;
import com.mabini.parking.log.DeniedAttempt;
import com.mabini.parking.log.DeniedAttemptRepository;
import com.mabini.parking.log.dto.LogResponse;
import com.mabini.parking.penalty.PenaltyService;
import com.mabini.parking.reservation.Reservation;
import com.mabini.parking.reservation.ReservationRepository;
import com.mabini.parking.user.User;
import com.mabini.parking.vehicle.Vehicle;
import com.mabini.parking.vehicle.VehicleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The gate decision. Today a staff member triggers it from the gate simulator; a camera device
 * can call the same logic later.
 *
 * Entry checks, in order: registered, approved, owner active, owner not suspended, not already
 * inside, has a reservation that is valid right now. Every refusal is recorded.
 */
@Service
public class GateService {

    private static final DateTimeFormatter FRIENDLY = DateTimeFormatter.ofPattern("MMM d, h:mm a");

    private final VehicleRepository vehicles;
    private final AccessLogRepository logs;
    private final DeniedAttemptRepository denied;
    private final ReservationRepository reservations;
    private final ParkingCapacityRepository capacities;
    private final AreaResolver areaResolver;
    private final RuntimeSettings props;
    private final PenaltyService penaltyService;
    private final Clock clock;
    private final SnapshotService snapshots;

    /** The gate photo of the request being handled (so deny/admit/leave can attach it). Cleared when the request ends. */
    private final ThreadLocal<String> photo = new ThreadLocal<>();
    private final com.mabini.parking.pilot.PilotService pilot;

    public GateService(VehicleRepository vehicles, AccessLogRepository logs, DeniedAttemptRepository denied,
                       ReservationRepository reservations, ParkingCapacityRepository capacities,
                       AreaResolver areaResolver, RuntimeSettings props, PenaltyService penaltyService, Clock clock,
                       SnapshotService snapshots, com.mabini.parking.pilot.PilotService pilot) {
        this.pilot = pilot;        this.vehicles = vehicles;
        this.logs = logs;
        this.denied = denied;
        this.reservations = reservations;
        this.capacities = capacities;
        this.areaResolver = areaResolver;
        this.props = props;
        this.penaltyService = penaltyService;
        this.clock = clock;
        this.snapshots = snapshots;
    }

    /* ------------------------- members: plate in, plate out ------------------------- */

    @Transactional
    public GateResult verify(Long staffId, GateRequest request) {
        String identifier = Identifiers.normalize(request.identifier());
        if (identifier.isEmpty()) {
            throw ApiException.badRequest("INVALID_IDENTIFIER", "Enter a plate number.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        return request.direction() == Direction.IN
                ? enter(staffId, identifier, now)
                : leave(identifier, now);
    }

    private GateResult enter(Long staffId, String identifier, LocalDateTime now) {
        Vehicle vehicle = vehicles.findByIdentifier(identifier).orElse(null);
        if (vehicle == null) {
            return deny(staffId, identifier, null, null, DenyReason.UNREGISTERED,
                    "This plate is not registered.", now);
        }
        return admit(staffId, identifier, vehicle, now);
    }

    /** The entry checks once the vehicle is known (found by its plate, or by its tag and plate). */
    private GateResult admit(Long staffId, String identifier, Vehicle vehicle, LocalDateTime now) {
        User owner = vehicle.getOwner();
        VehicleType type = vehicle.getVehicleType();
        String ownerName = owner.getFullName();

        if (vehicle.getStatus() != VehicleStatus.APPROVED) {
            return deny(staffId, identifier, ownerName, type, DenyReason.VEHICLE_NOT_APPROVED,
                    "This vehicle is not approved.", now);
        }
        if (!owner.isActive()) {
            return deny(staffId, identifier, ownerName, type, DenyReason.ACCOUNT_DISABLED,
                    "The owner's account is deactivated.", now);
        }
        if (owner.getSuspendedUntil() != null && owner.getSuspendedUntil().isAfter(now)) {
            return deny(staffId, identifier, ownerName, type, DenyReason.ACCOUNT_SUSPENDED,
                    "The owner is suspended from parking until " + owner.getSuspendedUntil().format(FRIENDLY) + ".", now);
        }
        if (logs.existsByVehicleIdAndExitTimeIsNull(vehicle.getId())) {
            return deny(staffId, identifier, ownerName, type, DenyReason.ALREADY_INSIDE,
                    "This vehicle is already recorded inside.", now);
        }

        int grace = props.reservation().graceMinutes();
        List<Reservation> usable = reservations.findUsable(
                vehicle.getId(), ReservationStatus.ACTIVE, now.plusMinutes(grace), now);
        if (usable.isEmpty()) {
            return deny(staffId, identifier, ownerName, type, DenyReason.NO_RESERVATION,
                    "No valid reservation for this time.", now);
        }
        Reservation reservation = usable.get(0);

        AccessLog entry = new AccessLog();
        entry.setVehicle(vehicle);
        entry.setIdentifierRead(identifier);
        entry.setVehicleType(type);
        entry.setReservation(reservation);
        entry.setArea(reservation.getArea());
        entry.setEntryTime(now);
        entry.setRecordedBy(staffId);
        entry.setEntryPhoto(photo.get());
        logs.save(entry);

        return new GateResult(true, null,
                "Entry recorded. The reservation ends " + reservation.getEndTime().format(FRIENDLY) + ".",
                Direction.IN, identifier, ownerName, type);
    }

    /* ------------------------- the gate hardware: plate + RFID tag ------------------------- */

    /**
     * What the gate hardware sends: the plate the camera read and/or the RFID tag the reader read.
     *
     * Entry: the plate is used first and the RFID tag is the backup. Either one is enough. If both are sent and they
     * belong to different vehicles, the entry is refused.
     * Exit: either one is enough, so a vehicle is never trapped inside by a misread.
     *
     * direction null means AUTOMATIC (used for the RFID reader): a vehicle that is inside is let out, and one that is
     * not inside is let in. The same vehicle is ignored for the RFID cooldown after its last entry or exit.
     * photoBase64 is the gate camera's photo (optional). It is saved and attached to the entry, exit or refusal.
     */
    @Transactional
    public GateResult verifyDevice(String rawPlate, String rawTag, Direction direction, String photoBase64) {
        return verifyDevice(rawPlate, rawTag, direction, photoBase64, false);
    }

    /** bothLanes: the photo shows IN | OUT side by side, so it is cropped to the lane the server decided on. */
    @Transactional
    public GateResult verifyDevice(String rawPlate, String rawTag, Direction direction, String photoBase64,
                                   boolean bothLanes) {
        String plate = Identifiers.normalize(rawPlate);
        String tag = Identifiers.normalizeTag(rawTag);
        if (plate.isEmpty() && tag.isEmpty()) {
            throw ApiException.badRequest("NOTHING_READ", "Send the plate, the RFID tag, or both.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (pilot.isActive()) {
            return pilot.record(plate, tag, direction, photoBase64, now, bothLanes);   // pilot test: everything is let through and recorded
        }
        String file = snapshots.save(photoBase64);
        photo.set(file);
        try {
            GateResult result = direction == null ? autoByDevice(plate, tag, now)
                    : direction == Direction.IN ? enterByDevice(plate, tag, now) : leaveByDevice(plate, tag, now);
            boolean recorded = !"COOLDOWN".equals(result.reason()) && !"NO_ENTRY_RECORD".equals(result.reason());
            if (file != null && !recorded) {
                snapshots.delete(file);   // nothing was written for this read, so the photo is not kept
            } else if (file != null && bothLanes) {
                snapshots.keepLane(file, result.direction());   // no direction (a denied card) keeps both lanes
            }
            return result;
        } finally {
            photo.remove();
        }
    }

    /** RFID: the direction is decided here. Inside means OUT, not inside means IN. */
    private GateResult autoByDevice(String plate, String tag, LocalDateTime now) {
        String shown = !plate.isEmpty() ? plate : shorten("TAG " + tag);
        Vehicle byPlate = plate.isEmpty() ? null : vehicles.findByIdentifier(plate).orElse(null);
        Vehicle byTag = tag.isEmpty() ? null : vehicles.findByRfidTag(tag).orElse(null);
        if (!tag.isEmpty() && byTag == null) {
            return deny(null, shown, null, null, DenyReason.UNKNOWN_TAG, "This RFID tag is not registered.", now);
        }
        if (byTag != null && byPlate != null && !byPlate.getId().equals(byTag.getId())) {
            return deny(null, shown, byTag.getOwner().getFullName(), byTag.getVehicleType(), DenyReason.TAG_MISMATCH,
                    "The plate and the RFID tag do not belong to the same vehicle.", now);
        }
        Vehicle vehicle = byTag != null ? byTag : byPlate;
        if (vehicle == null) {
            return deny(null, shown, null, null, DenyReason.UNREGISTERED, "This plate is not registered.", now);
        }

        AccessLog last = logs.findFirstByVehicleIdOrderByEntryTimeDesc(vehicle.getId()).orElse(null);
        boolean inside = last != null && last.getExitTime() == null;
        if (last != null) {
            LocalDateTime lastScan = inside ? last.getEntryTime() : last.getExitTime();
            LocalDateTime free = lastScan.plusMinutes(props.rfidCooldownMinutes());
            if (now.isBefore(free)) {
                long minutes = Math.max(1, (Duration.between(now, free).getSeconds() + 59) / 60);
                return new GateResult(false, DenyReason.COOLDOWN.name(),
                        "Already scanned. Try again in " + minutes + " minute" + (minutes == 1 ? "" : "s") + ".",
                        inside ? Direction.OUT : Direction.IN, vehicle.getIdentifier(),
                        vehicle.getOwner().getFullName(), vehicle.getVehicleType());
            }
        }
        return inside ? leave(vehicle.getIdentifier(), now) : admit(null, vehicle.getIdentifier(), vehicle, now);
    }

    private GateResult enterByDevice(String plate, String tag, LocalDateTime now) {
        String shown = !plate.isEmpty() ? plate : shorten("TAG " + tag);
        Vehicle byPlate = plate.isEmpty() ? null : vehicles.findByIdentifier(plate).orElse(null);
        Vehicle byTag = tag.isEmpty() ? null : vehicles.findByRfidTag(tag).orElse(null);

        if (!tag.isEmpty() && byTag == null) {
            return deny(null, shown, null, null, DenyReason.UNKNOWN_TAG, "This RFID tag is not registered.", now);
        }
        if (byTag != null && !plate.isEmpty()) {
            boolean samePlate = byPlate != null && byPlate.getId().equals(byTag.getId());
            // An unreadable or unregistered plate is forgiven when the tag is good, but a plate of ANOTHER vehicle never is.
            if (!samePlate && byPlate != null) {
                return deny(null, shown, byTag.getOwner().getFullName(), byTag.getVehicleType(), DenyReason.TAG_MISMATCH,
                        "The plate and the RFID tag do not belong to the same vehicle.", now);
            }
        }
        Vehicle vehicle = byTag != null ? byTag : byPlate;
        if (vehicle == null) {
            return deny(null, shown, null, null, DenyReason.UNREGISTERED, "This plate is not registered.", now);
        }
        return admit(null, vehicle.getIdentifier(), vehicle, now);
    }

    private GateResult leaveByDevice(String plate, String tag, LocalDateTime now) {
        String fromTag = tag.isEmpty() ? null : vehicles.findByRfidTag(tag).map(Vehicle::getIdentifier).orElse(null);
        // Whichever of the two matches a vehicle that is inside closes that visit.
        for (String candidate : new String[]{fromTag, plate}) {
            if (candidate != null && !candidate.isEmpty()
                    && logs.findFirstByIdentifierReadAndExitTimeIsNullOrderByEntryTimeDesc(candidate).isPresent()) {
                return leave(candidate, now);
            }
        }
        String any = fromTag != null ? fromTag : (!plate.isEmpty() ? plate : shorten("TAG " + tag));
        return leave(any, now);
    }

    private static String shorten(String text) {
        return text.length() <= 30 ? text : text.substring(0, 30);
    }

    /**
     * The plates the gate would let in RIGHT NOW: the vehicle is approved, the owner is active and not suspended,
     * the vehicle is not already inside, and it has a reservation that is valid at this moment. It applies the same
     * checks as enter(), without recording anything, so a gate controller can keep a copy of the list.
     */
    @Transactional(readOnly = true)
    public List<String> allowedPlatesNow() {
        LocalDateTime now = LocalDateTime.now(clock);
        int grace = props.reservation().graceMinutes();
        Set<String> plates = new TreeSet<>();
        for (Reservation r : reservations.findAllUsableNow(ReservationStatus.ACTIVE, now.plusMinutes(grace), now)) {
            Vehicle vehicle = r.getVehicle();
            User owner = vehicle.getOwner();
            boolean suspended = owner.getSuspendedUntil() != null && owner.getSuspendedUntil().isAfter(now);
            if (vehicle.getStatus() == VehicleStatus.APPROVED && owner.isActive() && !suspended
                    && !logs.existsByVehicleIdAndExitTimeIsNull(vehicle.getId())) {
                plates.add(vehicle.getIdentifier());
            }
        }
        return new ArrayList<>(plates);
    }

    private GateResult leave(String identifier, LocalDateTime now) {
        AccessLog open = logs.findFirstByIdentifierReadAndExitTimeIsNullOrderByEntryTimeDesc(identifier).orElse(null);
        if (open == null) {
            // Not an error: the vehicle may have been let in by hand and never recorded.
            return new GateResult(true, "NO_ENTRY_RECORD",
                    "No entry record for this plate, so there is nothing to close.",
                    Direction.OUT, identifier, null, null);
        }

        open.setExitPhoto(photo.get());
        boolean overstay = closeLog(open, now);
        return new GateResult(true, overstay ? "OVERSTAY" : null,
                overstay ? "Exit recorded. The vehicle stayed past its reservation." : "Exit recorded.",
                Direction.OUT, identifier, nameOf(open), open.getVehicleType());
    }

    /* ------------------------- visitors ------------------------- */

    @Transactional
    public GateResult visitorEntry(Long staffId, VisitorRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        String name = request.name().trim();
        VehicleType type = request.vehicleType();

        String identifier = Identifiers.normalize(request.identifier());
        if (!Identifiers.isValid(identifier)) {
            throw ApiException.badRequest("INVALID_IDENTIFIER",
                    "Enter the plate number using 2 to 12 letters and numbers.");
        }
        if (vehicles.existsByIdentifier(identifier)) {
            throw ApiException.badRequest("REGISTERED_PLATE",
                    "This plate belongs to a registered vehicle. Use the plate entry instead.");
        }

        // Visitors always use the general lot. Lock that row so two visitors can't take the last space together.
        ParkingCapacity capacity = capacities.findForUpdate(ParkingArea.GENERAL, type)
                .orElseThrow(() -> ApiException.conflict("NO_CAPACITY", "Parking is not available for this vehicle type."));

        if (logs.findFirstByIdentifierReadAndExitTimeIsNullOrderByEntryTimeDesc(identifier).isPresent()) {
            return deny(staffId, identifier, name, type, DenyReason.ALREADY_INSIDE,
                    "A vehicle with this plate is already recorded inside.", now);
        }
        if (logs.countByAreaAndVehicleTypeAndExitTimeIsNull(ParkingArea.GENERAL, type) >= capacity.getCapacity()) {
            return deny(staffId, identifier, name, type, DenyReason.LOT_FULL,
                    "No space is left for this vehicle type.", now);
        }

        AccessLog entry = new AccessLog();
        entry.setIdentifierRead(identifier);
        entry.setVisitorName(name);
        entry.setVisitReason(request.reason().trim());
        entry.setVehicleType(type);
        entry.setArea(ParkingArea.GENERAL);
        entry.setEntryTime(now);
        entry.setRecordedBy(staffId);
        logs.save(entry);

        return new GateResult(true, null, "Visitor recorded.", Direction.IN, identifier, name, type);
    }

    /* ------------------------- manual override ------------------------- */

    /**
     * Security lets a vehicle in by hand (system down, emergency, special permission). None of the
     * normal checks apply, but the entry is always marked as an override with the reason and the
     * staff member, so it can be reviewed later. A vehicle that is already inside is still refused.
     */
    @Transactional
    public GateResult overrideEntry(Long staffId, OverrideRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        String identifier = Identifiers.normalize(request.identifier());
        if (!Identifiers.isValid(identifier)) {
            throw ApiException.badRequest("INVALID_IDENTIFIER",
                    "Enter the plate number using 2 to 12 letters and numbers.");
        }

        Vehicle vehicle = vehicles.findByIdentifier(identifier).orElse(null);
        VehicleType type = vehicle != null ? vehicle.getVehicleType() : request.vehicleType();
        if (type == null) {
            throw ApiException.badRequest("VEHICLE_TYPE_REQUIRED",
                    "Choose the vehicle type, because this plate is not registered.");
        }
        if (logs.findFirstByIdentifierReadAndExitTimeIsNullOrderByEntryTimeDesc(identifier).isPresent()) {
            throw ApiException.conflict("ALREADY_INSIDE", "This vehicle is already recorded inside.");
        }

        String name;
        AccessLog entry = new AccessLog();
        if (vehicle != null) {
            entry.setVehicle(vehicle);
            name = vehicle.getOwner().getFullName();
        } else {
            name = (request.name() == null || request.name().isBlank()) ? "Unregistered vehicle" : request.name().trim();
            entry.setVisitorName(name);
        }
        entry.setIdentifierRead(identifier);
        entry.setVehicleType(type);
        entry.setArea(vehicle != null ? areaResolver.resolve(vehicle.getOwner(), type) : ParkingArea.GENERAL);
        entry.setEntryTime(now);
        entry.setOverride(true);
        entry.setOverrideReason(request.reason().trim());
        entry.setRecordedBy(staffId);
        logs.save(entry);

        return new GateResult(true, "OVERRIDE", "Manual override recorded. The reason is saved in the log.",
                Direction.IN, identifier, name, type);
    }

    /* ------------------------- who is inside / manual exit ------------------------- */

    @Transactional(readOnly = true)
    public List<LogResponse> inside() {
        return logs.findByExitTimeIsNullOrderByEntryTimeDesc().stream().map(LogResponse::from).toList();
    }

    /** Closes any open visit by its log id. This is how a visitor without a plate leaves. */
    @Transactional
    public LogResponse exitByLogId(Long logId) {
        AccessLog entry = logs.findById(logId)
                .orElseThrow(() -> ApiException.notFound("LOG_NOT_FOUND", "That visit was not found."));
        if (entry.getExitTime() != null) {
            throw ApiException.conflict("ALREADY_EXITED", "This vehicle is already recorded as exited.");
        }
        closeLog(entry, LocalDateTime.now(clock));
        return LogResponse.from(entry);
    }

    /* ------------------------- helpers ------------------------- */

    /** Sets the exit time, completes the reservation, and returns true if it was an overstay. */
    private boolean closeLog(AccessLog entry, LocalDateTime now) {
        entry.setExitTime(now);
        boolean overstay = false;
        Reservation reservation = entry.getReservation();
        if (reservation != null) {
            overstay = now.isAfter(reservation.getEndTime().plusMinutes(props.reservation().graceMinutes()));
            reservation.setStatus(ReservationStatus.COMPLETED);
            if (overstay) {
                penaltyService.applyOverstay(reservation, now);
            }
        }
        entry.setOverstay(overstay);
        return overstay;
    }

    private static String nameOf(AccessLog entry) {
        Vehicle vehicle = entry.getVehicle();
        return vehicle != null ? vehicle.getOwner().getFullName() : entry.getVisitorName();
    }

    /** Records the refusal and builds the answer. */
    private GateResult deny(Long staffId, String identifier, String ownerName, VehicleType type,
                            DenyReason reason, String message, LocalDateTime now) {
        DeniedAttempt attempt = new DeniedAttempt();
        attempt.setIdentifierRead(identifier);
        attempt.setReason(reason);
        attempt.setAttemptedAt(now);
        attempt.setRecordedBy(staffId);
        attempt.setPhoto(photo.get());
        denied.save(attempt);
        return new GateResult(false, reason.name(), message, Direction.IN, identifier, ownerName, type);
    }
}
