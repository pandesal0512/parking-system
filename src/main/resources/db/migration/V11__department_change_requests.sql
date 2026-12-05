-- A student or faculty member asks for a new course or department. The super admin approves or rejects it.
CREATE TABLE department_change_requests (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    user_id              BIGINT       NOT NULL,
    requested_department VARCHAR(20)  NOT NULL,
    status               VARCHAR(20)  NOT NULL,
    created_at           DATETIME(6)  NOT NULL,
    reviewed_by          BIGINT       NULL,
    reviewed_at          DATETIME(6)  NULL,
    review_note          VARCHAR(255) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_dept_requests_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_dept_requests_reviewer FOREIGN KEY (reviewed_by) REFERENCES users (id)
);
CREATE INDEX idx_dept_requests_status ON department_change_requests (status, created_at);
