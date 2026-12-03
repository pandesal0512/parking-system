-- Students upload their registration card (a PDF from the student portal) when they register a vehicle.
-- The super admin approves it. The PDF itself is kept on disk (file_name); the database keeps what was read from it.
CREATE TABLE registration_cards (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    user_id           BIGINT       NOT NULL,
    file_name         VARCHAR(100) NOT NULL,
    original_name     VARCHAR(255) NULL,
    student_number    VARCHAR(40)  NULL,
    student_name      VARCHAR(150) NULL,
    course            VARCHAR(150) NULL,
    year_level        VARCHAR(40)  NULL,
    block_name        VARCHAR(40)  NULL,
    school_year_term  VARCHAR(40)  NULL,
    portal_url        VARCHAR(500) NULL,
    status            VARCHAR(20)  NOT NULL,
    uploaded_at       DATETIME(6)  NOT NULL,
    reviewed_by       BIGINT       NULL,
    reviewed_at       DATETIME(6)  NULL,
    review_note       VARCHAR(255) NULL,
    CONSTRAINT pk_registration_cards PRIMARY KEY (id),
    CONSTRAINT uq_registration_cards_user UNIQUE (user_id),
    CONSTRAINT fk_registration_cards_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_registration_cards_reviewer FOREIGN KEY (reviewed_by) REFERENCES users (id)
);
CREATE INDEX idx_registration_cards_status ON registration_cards (status, uploaded_at);

-- One row per class meeting per weekday, read from the card.
CREATE TABLE class_schedule_entries (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    card_id       BIGINT       NOT NULL,
    day_of_week   VARCHAR(10)  NOT NULL,
    start_time    TIME         NOT NULL,
    end_time      TIME         NOT NULL,
    subject_code  VARCHAR(40)  NULL,
    title         VARCHAR(200) NULL,
    CONSTRAINT pk_class_schedule_entries PRIMARY KEY (id),
    CONSTRAINT fk_class_schedule_card FOREIGN KEY (card_id) REFERENCES registration_cards (id)
);
CREATE INDEX idx_class_schedule_card ON class_schedule_entries (card_id);

-- Where a reservation came from, and why it was asked for.
-- source: MANUAL (the calendar) or SCHEDULE (reserved from the approved class schedule).
-- reason: students must explain a manual reservation that is outside their class schedule.
ALTER TABLE reservations ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'MANUAL';
ALTER TABLE reservations ADD COLUMN reason VARCHAR(255) NULL;
