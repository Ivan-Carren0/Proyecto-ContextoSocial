CREATE TABLE trust_invitation (
    id UUID PRIMARY KEY,
    owner_account_id UUID NOT NULL,
    invited_email VARCHAR(254) NOT NULL,
    invited_name VARCHAR(100) NOT NULL,
    relationship_label VARCHAR(100) NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    resolved_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_trust_invitation_owner
        FOREIGN KEY (owner_account_id)
        REFERENCES account (id) ON DELETE CASCADE,

    CONSTRAINT uq_trust_invitation_token
        UNIQUE (token_hash),

    CONSTRAINT ck_trust_invitation_state
        CHECK (state IN (
            'PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED'
        )),

    CONSTRAINT ck_trust_invitation_email
        CHECK (invited_email = LOWER(TRIM(invited_email))),

    CONSTRAINT ck_trust_invitation_token_hash
        CHECK (LENGTH(token_hash) = 64),

    CONSTRAINT ck_trust_invitation_expiration
        CHECK (expires_at > created_at),

    CONSTRAINT ck_trust_invitation_resolution
        CHECK (
            (state = 'PENDING' AND resolved_at IS NULL)
            OR
            (state <> 'PENDING' AND resolved_at IS NOT NULL)
        )
);

CREATE INDEX ix_trust_invitation_owner_email_state
    ON trust_invitation (
        owner_account_id, invited_email, state
    );

CREATE INDEX ix_trust_invitation_expiration
    ON trust_invitation (state, expires_at);


CREATE TABLE trust_relationship (
    id UUID PRIMARY KEY,
    owner_account_id UUID NOT NULL,
    trusted_account_id UUID NOT NULL,
    invitation_id UUID NOT NULL,
    state VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_trust_relationship_owner
        FOREIGN KEY (owner_account_id)
        REFERENCES account (id) ON DELETE CASCADE,

    CONSTRAINT fk_trust_relationship_trusted
        FOREIGN KEY (trusted_account_id)
        REFERENCES account (id) ON DELETE CASCADE,

    CONSTRAINT fk_trust_relationship_invitation
        FOREIGN KEY (invitation_id)
        REFERENCES trust_invitation (id) ON DELETE CASCADE,

    CONSTRAINT uq_trust_relationship_accounts
        UNIQUE (owner_account_id, trusted_account_id),

    CONSTRAINT uq_trust_relationship_invitation
        UNIQUE (invitation_id),

    CONSTRAINT ck_trust_relationship_distinct_accounts
        CHECK (owner_account_id <> trusted_account_id),

    CONSTRAINT ck_trust_relationship_state
        CHECK (state IN ('ACTIVE', 'REVOKED')),

    CONSTRAINT ck_trust_relationship_revocation
        CHECK (
            (state = 'ACTIVE' AND revoked_at IS NULL)
            OR
            (state = 'REVOKED' AND revoked_at IS NOT NULL)
        )
);

CREATE INDEX ix_trust_relationship_trusted_state
    ON trust_relationship (trusted_account_id, state);


CREATE TABLE trust_permission (
    relationship_id UUID NOT NULL,
    category VARCHAR(40) NOT NULL,

    CONSTRAINT pk_trust_permission
        PRIMARY KEY (relationship_id, category),

    CONSTRAINT fk_trust_permission_relationship
        FOREIGN KEY (relationship_id)
        REFERENCES trust_relationship (id) ON DELETE CASCADE,

    CONSTRAINT ck_trust_permission_category
        CHECK (category IN (
            'ACTIVITIES_AND_ENROLLMENTS',
            'FRIENDSHIPS',
            'PUBLIC_PROFILES',
            'BLOCKED_USERS'
        ))
);