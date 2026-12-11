-- Optional profile picture: the name of the stored file (a small square JPEG).
ALTER TABLE users ADD COLUMN avatar VARCHAR(60) NULL;
