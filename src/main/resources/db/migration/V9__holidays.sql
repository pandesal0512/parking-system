-- Days the parking is closed. Staff (parking manager, super admin) add or remove days in the app.
-- Seeded with Philippine regular holidays for late 2026 and 2027. Eid al-Fitr and Eid al-Adha are not
-- seeded because their dates are proclaimed each year; staff add them when announced.
CREATE TABLE holidays (
    holiday_date DATE         NOT NULL PRIMARY KEY,
    name         VARCHAR(100) NOT NULL
);

INSERT INTO holidays (holiday_date, name) VALUES
    ('2026-08-31', 'National Heroes Day'),
    ('2026-11-30', 'Bonifacio Day'),
    ('2026-12-25', 'Christmas Day'),
    ('2026-12-30', 'Rizal Day'),
    ('2027-01-01', 'New Year''s Day'),
    ('2027-03-25', 'Maundy Thursday'),
    ('2027-03-26', 'Good Friday'),
    ('2027-04-09', 'Araw ng Kagitingan'),
    ('2027-05-01', 'Labor Day'),
    ('2027-06-12', 'Independence Day'),
    ('2027-08-30', 'National Heroes Day'),
    ('2027-11-30', 'Bonifacio Day'),
    ('2027-12-25', 'Christmas Day'),
    ('2027-12-30', 'Rizal Day');
