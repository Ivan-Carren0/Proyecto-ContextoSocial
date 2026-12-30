CREATE TABLE account (
    id UUID PRIMARY KEY,
    account_type VARCHAR(24) NOT NULL CHECK (account_type IN ('PERSON', 'ADMIN')),
    email_normalized VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('PENDING_REVIEW', 'ACTIVE', 'REJECTED')),
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    admin_approved BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_account_email_normalized UNIQUE (email_normalized),
    CONSTRAINT ck_account_email_normalized CHECK (email_normalized = LOWER(TRIM(email_normalized)))
);

CREATE TABLE person_profile (
    account_id UUID PRIMARY KEY,
    display_name VARCHAR(100) NOT NULL,
    birth_year INTEGER NOT NULL CHECK (birth_year > 0),
    personal_goal VARCHAR(120),
    commune VARCHAR(100),
    CONSTRAINT fk_person_profile_account FOREIGN KEY (account_id) REFERENCES account (id)
);

CREATE TABLE person_profile_interest (
    account_id UUID NOT NULL,
    interest VARCHAR(40) NOT NULL,
    CONSTRAINT pk_person_profile_interest PRIMARY KEY (account_id, interest),
    CONSTRAINT fk_person_interest_profile FOREIGN KEY (account_id) REFERENCES person_profile (account_id)
);

CREATE TABLE account_token (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL,
    purpose VARCHAR(32) NOT NULL CHECK (purpose IN ('EMAIL_VERIFICATION')),
    token_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_account_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_account_token_account FOREIGN KEY (account_id) REFERENCES account (id)
);

CREATE INDEX ix_account_token_lookup ON account_token (token_hash, purpose);

CREATE TABLE admin_account_review (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL,
    admin_id UUID NOT NULL,
    decision VARCHAR(16) NOT NULL CHECK (decision IN ('APPROVE', 'REJECT')),
    reason VARCHAR(500) NOT NULL,
    reviewed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_admin_review_account FOREIGN KEY (account_id) REFERENCES account (id),
    CONSTRAINT fk_admin_review_admin FOREIGN KEY (admin_id) REFERENCES account (id)
);

CREATE INDEX ix_admin_review_queue ON account (account_type, status, admin_approved, created_at);

CREATE TABLE app_bootstrap_lock (
    lock_key VARCHAR(40) PRIMARY KEY
);

INSERT INTO app_bootstrap_lock (lock_key) VALUES ('ADMIN_INITIAL');
