-- A student's registration card can reserve the class days automatically. Off by default; the student turns it on.
ALTER TABLE registration_cards ADD COLUMN auto_reserve BOOLEAN NOT NULL DEFAULT FALSE;
