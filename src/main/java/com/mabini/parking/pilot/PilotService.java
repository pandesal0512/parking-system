package com.mabini.parking.pilot;

import com.mabini.parking.audit.AuditService;
import com.mabini.parking.common.enums.Direction;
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
        scans.save(new PilotScan(now, actualDirection.name(), byCard ? "RFID" : "CAMERA",
                identifier, registered, file));

        return new GateResult(true, "PILOT", "Pilot test: recorded" + (registered ? "" : " (not registered)"),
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

    @Transactional
    public int deleteAll(Long actorId) {
        List<String> photos = scans.allPhotos();
        int n = scans.deleteEverything();
        photos.forEach(snapshots::delete);
        audit.record("PILOT_DATA_DELETED", "PILOT", null, n + " scans");
        return n;
    }
}
