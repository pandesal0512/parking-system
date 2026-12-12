-- Pilot test scans: kept apart from the visit log and the refused list. Deleted all at once after the test week.
CREATE TABLE pilot_scans (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    scanned_at  DATETIME(6)  NOT NULL,
    direction   VARCHAR(10)  NOT NULL,
    read_by     VARCHAR(10)  NOT NULL,
    identifier  VARCHAR(40)  NOT NULL,
    registered  BOOLEAN      NOT NULL,
    photo       VARCHAR(80)  NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_pilot_scanned ON pilot_scans (scanned_at);
