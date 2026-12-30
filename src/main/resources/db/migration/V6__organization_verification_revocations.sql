CREATE TABLE organization_verification_revocation (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    admin_id UUID NOT NULL,
    reason VARCHAR(500) NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_revocation_organization
        FOREIGN KEY (organization_id)
        REFERENCES organization_profile (account_id),

    CONSTRAINT fk_revocation_admin
        FOREIGN KEY (admin_id)
        REFERENCES account (id)
);

CREATE INDEX ix_revocation_organization
    ON organization_verification_revocation (organization_id);