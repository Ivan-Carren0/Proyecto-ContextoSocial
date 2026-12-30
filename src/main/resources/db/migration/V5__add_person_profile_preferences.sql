ALTER TABLE person_profile
    ADD COLUMN text_size VARCHAR(16) NOT NULL DEFAULT 'STANDARD';

ALTER TABLE person_profile
    ADD CONSTRAINT ck_person_profile_text_size
        CHECK (text_size IN ('STANDARD', 'MEDIUM', 'LARGE'));

ALTER TABLE person_profile
    ADD COLUMN support_needs VARCHAR(2000);
