CREATE TABLE activity_enrollment (
    id UUID PRIMARY KEY,
    person_account_id UUID NOT NULL,
    activity_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'CONFIRMED'
        CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    registered_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reminder_viewed_at TIMESTAMP WITH TIME ZONE,

    CONSTRAINT fk_activity_enrollment_person
        FOREIGN KEY (person_account_id) REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT fk_activity_enrollment_activity
        FOREIGN KEY (activity_id) REFERENCES activity (id) ON DELETE CASCADE,
    CONSTRAINT uq_activity_enrollment_person_activity
        UNIQUE (person_account_id, activity_id)
);

CREATE INDEX ix_activity_enrollment_activity_status
    ON activity_enrollment (activity_id, status);

CREATE INDEX ix_activity_enrollment_person_status
    ON activity_enrollment (person_account_id, status);

CREATE INDEX ix_activity_enrollment_reminder
    ON activity_enrollment (person_account_id, status, reminder_viewed_at, activity_id);
