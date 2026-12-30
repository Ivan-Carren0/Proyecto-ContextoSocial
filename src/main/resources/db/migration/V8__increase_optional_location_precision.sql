ALTER TABLE person_profile
    ALTER COLUMN approximate_latitude TYPE NUMERIC(6, 4);

ALTER TABLE person_profile
    ALTER COLUMN approximate_longitude TYPE NUMERIC(7, 4);
