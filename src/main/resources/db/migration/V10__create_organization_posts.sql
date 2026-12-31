ALTER TABLE activity
    ADD CONSTRAINT uq_activity_id_creator
    UNIQUE (id, creator_account_id);

CREATE TABLE organization_post (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    activity_id UUID NOT NULL,

    category VARCHAR(32) NOT NULL
        CHECK (category IN (
            'VACUNACION_SALUD',
            'BONOS_APOYOS',
            'ACTIVIDADES_SERVICIOS'
        )),

    title VARCHAR(150) NOT NULL,
    body VARCHAR(2000) NOT NULL,
    commune VARCHAR(100) NOT NULL,
    highlighted BOOLEAN NOT NULL DEFAULT FALSE,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_post_organization
        FOREIGN KEY (organization_id)
        REFERENCES organization_profile (account_id)
        ON DELETE CASCADE,

    CONSTRAINT fk_post_activity_owner
        FOREIGN KEY (activity_id, organization_id)
        REFERENCES activity (id, creator_account_id)
        ON DELETE CASCADE
);

CREATE INDEX ix_post_organization
    ON organization_post (organization_id);

CREATE INDEX ix_post_activity
    ON organization_post (activity_id);

CREATE INDEX ix_post_expiration
    ON organization_post (expires_at);