ALTER TABLE organization_profile
    ADD COLUMN legal_name VARCHAR(150) NOT NULL;
ALTER TABLE organization_profile
    ADD COLUMN rut_normalized VARCHAR(12) NOT NULL;
ALTER TABLE organization_profile
    ADD COLUMN contact_email VARCHAR(254) NOT NULL;
ALTER TABLE organization_profile
    ADD COLUMN org_type VARCHAR(100) NOT NULL;
ALTER TABLE organization_profile
    ADD COLUMN responsible_name VARCHAR(150) NOT NULL;
ALTER TABLE organization_profile
    ADD CONSTRAINT uq_organization_rut_normalized
    UNIQUE (rut_normalized);

CREATE TABLE organization_submission (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    submitted_fields TEXT NOT NULL,
    submitted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_submission_organization
        FOREIGN KEY (organization_id)
        REFERENCES organization_profile (account_id)
        ON DELETE CASCADE
);

CREATE INDEX ix_submission_organization
    ON organization_submission (organization_id);