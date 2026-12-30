DROP INDEX ix_admin_review_queue;
ALTER TABLE account ADD COLUMN account_type_new VARCHAR(24);
UPDATE account SET account_type_new = account_type;
ALTER TABLE account DROP COLUMN account_type;
ALTER TABLE account RENAME COLUMN account_type_new TO account_type;
ALTER TABLE account ALTER COLUMN account_type SET NOT NULL;
ALTER TABLE account ADD CONSTRAINT ck_account_account_type
    CHECK (account_type IN ('PERSON', 'ORGANIZATION', 'ADMIN'));
CREATE INDEX ix_admin_review_queue ON account (account_type, status, admin_approved, created_at);

DROP INDEX ix_account_token_lookup;
ALTER TABLE account_token ADD COLUMN purpose_new VARCHAR(32);
UPDATE account_token SET purpose_new = purpose;
ALTER TABLE account_token DROP COLUMN purpose;
ALTER TABLE account_token RENAME COLUMN purpose_new TO purpose;
ALTER TABLE account_token ALTER COLUMN purpose SET NOT NULL;
ALTER TABLE account_token ADD CONSTRAINT ck_account_token_purpose
    CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET'));
CREATE INDEX ix_account_token_lookup ON account_token (token_hash, purpose);

CREATE TABLE auth_rate_limit_guard (
    lock_key VARCHAR(40) PRIMARY KEY
);
INSERT INTO auth_rate_limit_guard (lock_key) VALUES ('GLOBAL');

CREATE TABLE auth_rate_limit (
    bucket_hash VARCHAR(64) PRIMARY KEY,
    window_started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts INTEGER NOT NULL CHECK (attempts > 0)
);

CREATE TABLE account_session (
    session_hash VARCHAR(64) PRIMARY KEY,
    account_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_access_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_account_session_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE
);
CREATE INDEX ix_account_session_expiry ON account_session (expires_at);
CREATE INDEX ix_account_session_account ON account_session (account_id);
