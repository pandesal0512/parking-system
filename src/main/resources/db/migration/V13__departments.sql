-- The course or department list is now: CCS, CLA, EDUC, HS, CBAA, CCJE, CNM.
-- Existing values move to the closest new code, so nobody loses their department.
UPDATE users SET department = 'CCS'  WHERE department = 'BSCS';
UPDATE users SET department = 'CBAA' WHERE department = 'BSBA';
UPDATE users SET department = 'CCJE' WHERE department = 'BSCRIM';
UPDATE users SET department = 'HS'   WHERE department = 'BSN';
UPDATE users SET department = 'EDUC' WHERE department = 'BSED';

UPDATE department_change_requests SET requested_department = 'CCS'  WHERE requested_department = 'BSCS';
UPDATE department_change_requests SET requested_department = 'CBAA' WHERE requested_department = 'BSBA';
UPDATE department_change_requests SET requested_department = 'CCJE' WHERE requested_department = 'BSCRIM';
UPDATE department_change_requests SET requested_department = 'HS'   WHERE requested_department = 'BSN';
UPDATE department_change_requests SET requested_department = 'EDUC' WHERE requested_department = 'BSED';
