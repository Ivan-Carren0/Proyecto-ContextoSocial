ALTER TABLE activity
    ADD COLUMN commune VARCHAR(100);

ALTER TABLE activity
    ADD COLUMN location_latitude NUMERIC(6, 4);

ALTER TABLE activity
    ADD COLUMN location_longitude NUMERIC(7, 4);

ALTER TABLE activity
    ADD CONSTRAINT ck_activity_location_coordinate_pair CHECK (
        (location_latitude IS NULL AND location_longitude IS NULL)
        OR (location_latitude IS NOT NULL AND location_longitude IS NOT NULL)
    );

ALTER TABLE activity
    ADD CONSTRAINT ck_activity_location_coordinate_ranges CHECK (
        (location_latitude IS NULL OR location_latitude BETWEEN -90.0000 AND 90.0000)
        AND (location_longitude IS NULL OR location_longitude BETWEEN -180.0000 AND 180.0000)
    );

CREATE INDEX ix_activity_commune_starts_at ON activity (commune, starts_at);
