CREATE TABLE goal_progress_event (
    id UUID PRIMARY KEY,
    person_id UUID NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    source_id UUID NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_goal_progress_event_person
        FOREIGN KEY (person_id)
        REFERENCES account (id)
        ON DELETE CASCADE,

    CONSTRAINT ck_goal_progress_event_type
        CHECK (
            event_type IN (
                'ACTIVITY_COMPLETED',
                'FRIENDSHIP_ACCEPTED'
            )
        ),

    CONSTRAINT uq_goal_progress_event_source
        UNIQUE (person_id, event_type, source_id),
    CONSTRAINT ck_goal_progress_event_dates
        CHECK (occurred_at <= created_at)
);

CREATE INDEX ix_goal_progress_event_person_date
    ON goal_progress_event (person_id, occurred_at);
CREATE TABLE notification_preference (
    person_id UUID PRIMARY KEY,
    event_reminder_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    nearby_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_notification_preference_person
        FOREIGN KEY (person_id)
        REFERENCES account (id)
        ON DELETE CASCADE
);