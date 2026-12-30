ALTER TABLE person_profile
    ADD COLUMN location_enabled BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE person_profile
    ADD COLUMN approximate_latitude NUMERIC(4, 2);

ALTER TABLE person_profile
    ADD COLUMN approximate_longitude NUMERIC(5, 2);

ALTER TABLE person_profile
    ADD CONSTRAINT ck_person_profile_location_ranges CHECK (
        (approximate_latitude IS NULL OR approximate_latitude BETWEEN -90.00 AND 90.00)
        AND (approximate_longitude IS NULL OR approximate_longitude BETWEEN -180.00 AND 180.00)
    );

ALTER TABLE person_profile
    ADD CONSTRAINT ck_person_profile_location_pair CHECK (
        (location_enabled = FALSE AND approximate_latitude IS NULL AND approximate_longitude IS NULL)
        OR (location_enabled = TRUE AND approximate_latitude IS NOT NULL AND approximate_longitude IS NOT NULL)
    );
