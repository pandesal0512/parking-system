-- A scan that waited in the gate computer's queue carries an id, so sending it twice never records it twice.
ALTER TABLE pilot_scans ADD COLUMN client_id VARCHAR(40);
CREATE UNIQUE INDEX uq_pilot_client_id ON pilot_scans (client_id);
