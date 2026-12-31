ALTER TABLE person_profile
    ADD COLUMN show_photo_in_activity BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE person_profile
    ADD COLUMN show_interests_in_activity BOOLEAN NOT NULL DEFAULT FALSE;
