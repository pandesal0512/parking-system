-- The course (students) or department (faculty) chosen at registration. Staff and personnel have none (NULL).
ALTER TABLE users ADD COLUMN department VARCHAR(20) NULL;
