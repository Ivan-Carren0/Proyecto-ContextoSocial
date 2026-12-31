CREATE TABLE saved_activity (
    person_account_id UUID NOT NULL,
    activity_id UUID NOT NULL,
    CONSTRAINT pk_saved_activity PRIMARY KEY (person_account_id, activity_id),
    CONSTRAINT fk_saved_activity_person FOREIGN KEY (person_account_id)
        REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT fk_saved_activity_activity FOREIGN KEY (activity_id)
        REFERENCES activity (id) ON DELETE CASCADE
);

CREATE INDEX ix_saved_activity_activity_id ON saved_activity (activity_id);
