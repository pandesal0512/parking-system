-- A record of what staff did: approvals, rejections, deactivations, resets, and what they looked at.
CREATE TABLE audit_log (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    created_at     DATETIME(6)  NOT NULL,
    actor_id       BIGINT       NULL,
    actor_username VARCHAR(30)  NOT NULL,
    action         VARCHAR(40)  NOT NULL,
    target_type    VARCHAR(30)  NOT NULL,
    target_id      VARCHAR(40)  NULL,
    details        VARCHAR(255) NULL,
    PRIMARY KEY (id)
);
CREATE INDEX idx_audit_created ON audit_log (created_at);
