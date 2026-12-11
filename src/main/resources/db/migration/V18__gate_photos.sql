-- A photo from the gate camera is saved with each entry, exit and refused attempt. Only the file name is stored here.
ALTER TABLE access_logs ADD COLUMN entry_photo VARCHAR(60) NULL;
ALTER TABLE access_logs ADD COLUMN exit_photo VARCHAR(60) NULL;
ALTER TABLE denied_attempts ADD COLUMN photo VARCHAR(60) NULL;
