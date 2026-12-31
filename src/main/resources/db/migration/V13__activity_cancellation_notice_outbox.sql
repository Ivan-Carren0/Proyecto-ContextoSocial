CREATE TABLE activity_cancellation_notice (
    id UUID PRIMARY KEY,
    activity_id UUID NOT NULL REFERENCES activity(id),
    person_account_id UUID NOT NULL REFERENCES account(id),
    recipient_email VARCHAR(254),
    activity_title VARCHAR(120),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    lease_until TIMESTAMP WITH TIME ZONE,
    lease_token UUID,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    sent_at TIMESTAMP WITH TIME ZONE,
    last_error_code VARCHAR(64),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_activity_cancellation_notice_status
        CHECK (status IN ('PENDING', 'SENDING', 'SENT')),
    CONSTRAINT ck_activity_cancellation_notice_attempts
        CHECK (attempt_count >= 0),
    CONSTRAINT ck_activity_cancellation_notice_sent_at
        CHECK ((status = 'SENT' AND sent_at IS NOT NULL)
            OR (status <> 'SENT' AND sent_at IS NULL)),
    CONSTRAINT ck_activity_cancellation_notice_snapshot
        CHECK ((recipient_email IS NOT NULL AND activity_title IS NOT NULL)
            OR (status = 'SENT' AND recipient_email IS NULL AND activity_title IS NULL)),
    CONSTRAINT ck_activity_cancellation_notice_lease
        CHECK ((status = 'SENDING' AND lease_until IS NOT NULL AND lease_token IS NOT NULL)
            OR (status <> 'SENDING' AND lease_until IS NULL AND lease_token IS NULL)),
    CONSTRAINT uq_activity_cancellation_notice_activity_person
        UNIQUE (activity_id, person_account_id)
);

CREATE INDEX ix_activity_cancellation_notice_due
    ON activity_cancellation_notice (status, available_at, lease_until, created_at);

CREATE INDEX ix_activity_cancellation_notice_sent_at
    ON activity_cancellation_notice (status, sent_at, id);
