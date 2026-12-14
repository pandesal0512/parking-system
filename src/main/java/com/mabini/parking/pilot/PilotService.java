package com.mabini.parking.pilot;

import com.mabini.parking.audit.AuditService;
import com.mabini.parking.common.Identifiers;
import com.mabini.parking.common.enums.Direction;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.gate.SnapshotService;
import com.mabini.parking.gate.dto.GateResult;
import com.mabini.parking.pilot.dto.PilotDtos;
import com.mabini.parking.settings.RuntimeSettings;
import com.mabini.parking.settings.SettingsService;
import com.mabini.parking.vehicle.VehicleRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The pilot test: while it is on, the gate accepts every scan, registered or not,
 * and records it only in the pilot log.
 */
@Service
public class PilotService {

    private final PilotScanRepository scans;
    private final VehicleRepository vehicles;
    private final SnapshotService snapshots;
    private final RuntimeSettings runtime;
    private final SettingsService settings;
    private final AuditService audit;
    private final Clock clock;

    public PilotService(PilotScanRepository scans, VehicleRepository vehicles, SnapshotService snapshots,
                        RuntimeSettings runtime, SettingsService settings, AuditService audit, Clock clock) {
        this.scans = scans;
        this.vehicles = vehicles;
        this.snapshots = snapshots;
        this.runtime = runtime;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
    }

    public boolean isActive() {
        return runtime.pilotOn();
    }

    /** RFID direction is inferred from that card's most recent pilot scan: IN, then OUT, then IN. */
    @Transactional
    public GateResult record(String plate, String tag, Direction direction, String photoBase64, LocalDateTime now) {
        return record(plate, tag, direction, photoBase64, now, false);
    }

    @Transactional
    public GateResult record(String plate, String tag, Direction direction, String photoBase64, LocalDateTime now,
                             boolean bothLanes) {
        return record(plate, tag, direction, photoBase64, now, bothLanes, null);
    }

    /**
     * A scan that waited in the gate computer's queue while the network was down. It keeps the time it was really read
     * and its client id: if the id is already recorded (a retry after a half-finished upload) nothing is added again.
     */
    @Transactional
    public GateResult recordQueued(String plate, String tag, Direction direction, String photoBase64,
                                   LocalDateTime scannedAt, boolean bothLanes, String clientId) {
        LocalDateTime now = LocalDateTime.now(clock);
        // A wrong clock on the gate computer must not put a scan in the future.
        LocalDateTime when = scannedAt == null || scannedAt.isAfter(now.plusMinutes(5)) ? now : scannedAt;
        if (clientId != null && !clientId.isBlank() && scans.existsByClientId(clientId)) {
            String identifier = (plate == null || plate.isBlank()) ? (tag == null ? "" : tag.trim()) : plate.trim();
            return new GateResult(true, "PILOT", "Field test: already recorded", direction, identifier, null, null);
        }
        return record(plate, tag, direction, photoBase64, when, bothLanes,
                clientId == null || clientId.isBlank() ? null : clientId);
    }

    private GateResult record(String plate, String tag, Direction direction, String photoBase64, LocalDateTime now,
                              boolean bothLanes, String clientId) {
        boolean byCard = plate == null || plate.isBlank();
        String identifier = byCard ? (tag == null ? "" : tag.trim()) : plate.trim();

        var vehicle = byCard ? vehicles.findByRfidTag(identifier).orElse(null)
                : vehicles.findByIdentifier(identifier).orElse(null);
        boolean registered = vehicle != null;

        Direction actualDirection = direction;
        if (byCard && actualDirection == null) {
            var previous = scans.latestForIdentifier(identifier, PageRequest.of(0, 1));
            actualDirection = previous.isEmpty() || !"IN".equals(previous.get(0).getDirection())
                    ? Direction.IN : Direction.OUT;
        }
        // Keep a safe default for any caller that does not provide a direction.
        if (actualDirection == null) actualDirection = Direction.IN;

        String file = snapshots.save(photoBase64);
        if (bothLanes) {
            snapshots.keepLane(file, actualDirection);
        }
        scans.save(new PilotScan(now, actualDirection.name(), byCard ? "RFID" : "CAMERA",
                identifier, registered, file).withClientId(clientId));

        return new GateResult(true, "PILOT", "Field test: recorded" + (registered ? "" : " (not registered)"),
                actualDirection, identifier, null, null);
    }

    @Transactional
    public void start(Long actorId) {
        settings.update(Map.of("pilot.on", "true"), actorId);
        runtime.refresh();
        audit.record("PILOT_STARTED", "PILOT", null, null);
    }

    @Transactional
    public void stop(Long actorId) {
        settings.update(Map.of("pilot.on", "false"), actorId);
        runtime.refresh();
        audit.record("PILOT_STOPPED", "PILOT", null, null);
    }

    public PilotDtos.Status status() {
        return new PilotDtos.Status(runtime.pilotOn(), scans.count());
    }

    public List<PilotScan> between(LocalDate from, LocalDate to) {
        return scans.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    public PilotDtos.Summary summary(List<PilotScan> list) {
        long entries = 0, exits = 0, registered = 0, byCamera = 0, byRfid = 0;
        Set<String> different = new HashSet<>();
        for (PilotScan s : list) {
            if ("IN".equals(s.getDirection())) entries++;
            if ("OUT".equals(s.getDirection())) exits++;
            if (s.isRegistered()) registered++;
            if ("CAMERA".equals(s.getReadBy())) byCamera++;
            if ("RFID".equals(s.getReadBy())) byRfid++;
            different.add(s.getIdentifier());
        }
        return new PilotDtos.Summary(list.size(), entries, exits, registered, list.size() - registered,
                byCamera, byRfid, different.size());
    }

    /** Fixes a plate (or card) the camera or reader got wrong. The registered flag is worked out again. */
    @Transactional
    public PilotDtos.Row correct(Long id, String rawIdentifier, Long actorId) {
        PilotScan scan = scans.findById(id)
                .orElseThrow(() -> ApiException.notFound("SCAN_NOT_FOUND", "That scan no longer exists."));
        boolean byCard = "RFID".equals(scan.getReadBy());
        String identifier = byCard ? Identifiers.normalizeTag(rawIdentifier) : Identifiers.normalize(rawIdentifier);
        if (identifier.isEmpty()) {
            throw ApiException.badRequest("IDENTIFIER_REQUIRED", byCard ? "Enter the card number." : "Enter the plate number.");
        }
        if (identifier.length() > 40) {
            throw ApiException.badRequest("IDENTIFIER_TOO_LONG", "That is too long.");
        }
        boolean registered = byCard ? vehicles.findByRfidTag(identifier).isPresent()
                : vehicles.findByIdentifier(identifier).isPresent();
        String before = scan.getIdentifier();
        scan.correct(identifier, registered);
        audit.record("PILOT_SCAN_CORRECTED", "PILOT", id, before + " to " + identifier);
        return PilotDtos.Row.from(scan);
    }

    /** All scans of the range as CSV text (no row limit). A cell that starts like a formula gets a leading quote. */
    public String csv(LocalDate from, LocalDate to) {
        StringBuilder out = new StringBuilder("when,direction,read_by,plate_or_card,registered,photo\n");
        for (PilotScan s : between(from, to)) {
            out.append(cell(s.getScannedAt().toString())).append(',')
                    .append(cell(s.getDirection())).append(',')
                    .append(cell(s.getReadBy())).append(',')
                    .append(cell(s.getIdentifier())).append(',')
                    .append(cell(s.isRegistered() ? "registered" : "not registered")).append(',')
                    .append(cell(s.getPhoto() == null ? "" : s.getPhoto())).append('\n');
        }
        return out.toString();
    }

    private static String cell(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    @Transactional
    public int deleteAll(Long actorId) {
        List<String> photos = scans.allPhotos();
        int n = scans.deleteEverything();
        photos.forEach(snapshots::delete);
        audit.record("PILOT_DATA_DELETED", "PILOT", null, n + " scans");
        return n;
    }
}
