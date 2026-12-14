package com.mabini.parking.pilot;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** One scan during the pilot test: what was read, when, and whether the vehicle is registered. */
@Entity
@Table(name = "pilot_scans")
public class PilotScan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "scanned_at", nullable = false)
    private LocalDateTime scannedAt;

    @Column(name = "direction", nullable = false, length = 10)
    private String direction;

    @Column(name = "read_by", nullable = false, length = 10)
    private String readBy;

    @Column(name = "identifier", nullable = false, length = 40)
    private String identifier;

    @Column(name = "registered", nullable = false)
    private boolean registered;

    @Column(name = "photo", length = 80)
    private String photo;

    @Column(name = "client_id", length = 40)
    private String clientId;

    protected PilotScan() {
        // for JPA
    }

    public PilotScan(LocalDateTime scannedAt, String direction, String readBy, String identifier,
                     boolean registered, String photo) {
        this.scannedAt = scannedAt;
        this.direction = direction;
        this.readBy = readBy;
        this.identifier = identifier;
        this.registered = registered;
        this.photo = photo;
    }

    public PilotScan withClientId(String clientId) {
        this.clientId = clientId;
        return this;
    }

    public Long getId() { return id; }
    public LocalDateTime getScannedAt() { return scannedAt; }
    public String getDirection() { return direction; }
    public String getReadBy() { return readBy; }
    public String getIdentifier() { return identifier; }
    public boolean isRegistered() { return registered; }
    public String getPhoto() { return photo; }

    /** A wrong read fixed by hand. */
    public void correct(String identifier, boolean registered) {
        this.identifier = identifier;
        this.registered = registered;
    }
}
