-- Each vehicle can carry one RFID tag. The gate reads the tag and the plate and checks they belong to the same vehicle.
ALTER TABLE vehicles ADD COLUMN rfid_tag VARCHAR(40) NULL;
CREATE UNIQUE INDEX uq_vehicles_rfid_tag ON vehicles (rfid_tag);
