CREATE TABLE organization_profile (
    account_id UUID PRIMARY KEY,
    verification_state VARCHAR(16) NOT NULL CHECK (verification_state IN ('PENDING', 'VERIFIED', 'REJECTED', 'REVOKED')),
    CONSTRAINT fk_organization_profile_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE
);

CREATE TABLE activity (
    id UUID PRIMARY KEY,
    creator_account_id UUID NOT NULL,
    title VARCHAR(120) NOT NULL,
    category VARCHAR(80) NOT NULL,
    description VARCHAR(2000),
    starts_at TIMESTAMP WITH TIME ZONE NOT NULL,
    duration_minutes INTEGER NOT NULL CHECK (duration_minutes > 0),
    capacity INTEGER NOT NULL CHECK (capacity > 0),
    location_text VARCHAR(200) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PUBLISHED', 'CANCELLED', 'COMPLETED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_activity_creator_account FOREIGN KEY (creator_account_id) REFERENCES account (id) ON DELETE CASCADE
);

CREATE INDEX ix_activity_creator_starts_at ON activity (creator_account_id, starts_at);
CREATE INDEX ix_activity_status_starts_at ON activity (status, starts_at);

CREATE TABLE activity_accessibility_option (
    activity_id UUID NOT NULL,
    option_text VARCHAR(200) NOT NULL,
    CONSTRAINT pk_activity_accessibility_option PRIMARY KEY (activity_id, option_text),
    CONSTRAINT fk_activity_accessibility_activity FOREIGN KEY (activity_id) REFERENCES activity (id) ON DELETE CASCADE
);
