ALTER TABLE trust_permission
    DROP CONSTRAINT ck_trust_permission_category;

ALTER TABLE trust_permission
    ADD CONSTRAINT ck_trust_permission_category
        CHECK (category IN (
            'ACTIVITIES_AND_ENROLLMENTS',
            'FRIENDSHIPS',
            'PUBLIC_PROFILES',
            'BLOCKED_USERS',
            'EMERGENCY_ALERTS'
        ));

CREATE TABLE emergency_alert (
    id UUID PRIMARY KEY,
    owner_account_id UUID NOT NULL,
    idempotency_key VARCHAR(36) NOT NULL,
    state VARCHAR(16) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    escalation_ready_at TIMESTAMP WITH TIME ZONE NOT NULL,
    response_at TIMESTAMP WITH TIME ZONE,
    responder_account_id UUID,
    cancelled_at TIMESTAMP WITH TIME ZONE,
    call_actions_available_at TIMESTAMP WITH TIME ZONE,
    approximate_latitude NUMERIC(6, 4),
    approximate_longitude NUMERIC(7, 4),
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_emergency_alert_owner
        FOREIGN KEY (owner_account_id) REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT fk_emergency_alert_responder
        FOREIGN KEY (responder_account_id) REFERENCES account (id) ON DELETE SET NULL,
    CONSTRAINT uq_emergency_alert_owner_key
        UNIQUE (owner_account_id, idempotency_key),
    CONSTRAINT ck_emergency_alert_state
        CHECK (state IN ('CREATED', 'SENT', 'RESPONDED', 'NO_RESPONSE', 'CANCELLED')),
    CONSTRAINT ck_emergency_alert_key
        CHECK (LENGTH(idempotency_key) = 36),
    CONSTRAINT ck_emergency_alert_deadline
        CHECK (escalation_ready_at > started_at),
    CONSTRAINT ck_emergency_alert_response
        CHECK ((state = 'RESPONDED' AND response_at IS NOT NULL)
            OR (state <> 'RESPONDED' AND response_at IS NULL AND responder_account_id IS NULL)),
    CONSTRAINT ck_emergency_alert_cancelled
        CHECK ((state = 'CANCELLED' AND cancelled_at IS NOT NULL)
            OR (state <> 'CANCELLED' AND cancelled_at IS NULL)),
    CONSTRAINT ck_emergency_alert_location_pair
        CHECK ((approximate_latitude IS NULL AND approximate_longitude IS NULL)
            OR (approximate_latitude IS NOT NULL AND approximate_longitude IS NOT NULL)),
    CONSTRAINT ck_emergency_alert_latitude
        CHECK (approximate_latitude IS NULL OR approximate_latitude BETWEEN -90 AND 90),
    CONSTRAINT ck_emergency_alert_longitude
        CHECK (approximate_longitude IS NULL OR approximate_longitude BETWEEN -180 AND 180)
);

CREATE INDEX ix_emergency_alert_owner_started
    ON emergency_alert (owner_account_id, started_at DESC);

CREATE INDEX ix_emergency_alert_escalation
    ON emergency_alert (state, escalation_ready_at);

CREATE TABLE emergency_alert_delivery (
    id UUID PRIMARY KEY,
    alert_id UUID NOT NULL,
    relationship_id UUID NOT NULL,
    recipient_account_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    lease_until TIMESTAMP WITH TIME ZONE,
    lease_token UUID,
    sent_at TIMESTAMP WITH TIME ZONE,
    last_error_code VARCHAR(40),
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_emergency_delivery_alert
        FOREIGN KEY (alert_id) REFERENCES emergency_alert (id) ON DELETE CASCADE,
    CONSTRAINT fk_emergency_delivery_relationship
        FOREIGN KEY (relationship_id) REFERENCES trust_relationship (id) ON DELETE CASCADE,
    CONSTRAINT fk_emergency_delivery_recipient
        FOREIGN KEY (recipient_account_id) REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT uq_emergency_delivery_alert_relationship
        UNIQUE (alert_id, relationship_id),
    CONSTRAINT ck_emergency_delivery_status
        CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'CANCELLED', 'FAILED')),
    CONSTRAINT ck_emergency_delivery_attempt_count
        CHECK (attempt_count >= 0),
    CONSTRAINT ck_emergency_delivery_lease
        CHECK ((status = 'SENDING' AND lease_until IS NOT NULL AND lease_token IS NOT NULL)
            OR (status <> 'SENDING' AND lease_until IS NULL AND lease_token IS NULL)),
    CONSTRAINT ck_emergency_delivery_sent
        CHECK ((status = 'SENT' AND sent_at IS NOT NULL)
            OR (status <> 'SENT' AND sent_at IS NULL))
);

CREATE INDEX ix_emergency_delivery_due
    ON emergency_alert_delivery (status, available_at, lease_until);

CREATE INDEX ix_emergency_delivery_relationship_status
    ON emergency_alert_delivery (relationship_id, status);

CREATE INDEX ix_emergency_delivery_alert_status
    ON emergency_alert_delivery (alert_id, status);
