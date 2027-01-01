ALTER TABLE account
    ADD COLUMN moderation_blocked BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE moderation_report (
    id UUID PRIMARY KEY,
    reporter_account_id UUID NOT NULL,
    target_type VARCHAR(16) NOT NULL,
    target_account_id UUID,
    target_activity_id UUID,
    reason_code VARCHAR(48) NOT NULL,
    other_description TEXT,
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_by_admin_id UUID,
    reviewed_at TIMESTAMP WITH TIME ZONE,
    decision VARCHAR(24),
    decision_reason TEXT,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_moderation_report_reporter FOREIGN KEY (reporter_account_id) REFERENCES account(id),
    CONSTRAINT fk_moderation_report_target_account FOREIGN KEY (target_account_id) REFERENCES account(id),
    CONSTRAINT fk_moderation_report_target_activity FOREIGN KEY (target_activity_id) REFERENCES activity(id),
    CONSTRAINT fk_moderation_report_admin FOREIGN KEY (reviewed_by_admin_id) REFERENCES account(id),
    CONSTRAINT ck_moderation_report_target CHECK (
        (target_type IN ('PERSON', 'ORGANIZATION') AND target_account_id IS NOT NULL AND target_activity_id IS NULL)
        OR (target_type = 'ACTIVITY' AND target_account_id IS NULL AND target_activity_id IS NOT NULL)
    ),
    CONSTRAINT ck_moderation_report_reason CHECK (reason_code IN (
        'ACOSO_O_INTIMIDACION', 'DISCRIMINACION_U_ODIO',
        'AMENAZA_O_RIESGO_PARA_PARTICIPANTES', 'CONTENIDO_INAPROPIADO',
        'SPAM_O_PROMOCION_NO_AUTORIZADA', 'ESTAFA_O_FRAUDE',
        'SUPLANTACION_O_DATOS_FALSOS', 'INCUMPLIMIENTO_DE_NORMAS', 'OTROS'
    )),
    CONSTRAINT ck_moderation_report_status CHECK (
        status IN ('PENDING', 'CONFIRMED_VIOLATION', 'NO_VIOLATION')
    ),
    CONSTRAINT ck_moderation_report_decision CHECK (
        (status = 'PENDING' AND reviewed_by_admin_id IS NULL AND reviewed_at IS NULL
            AND decision IS NULL AND decision_reason IS NULL)
        OR (status = 'CONFIRMED_VIOLATION' AND reviewed_by_admin_id IS NOT NULL AND reviewed_at IS NOT NULL
            AND decision = 'CONFIRMED_VIOLATION' AND decision_reason IS NOT NULL)
        OR (status = 'NO_VIOLATION' AND reviewed_by_admin_id IS NOT NULL AND reviewed_at IS NOT NULL
            AND decision = 'NO_VIOLATION' AND decision_reason IS NOT NULL)
    ),
    CONSTRAINT ck_moderation_report_other CHECK (reason_code <> 'OTROS' OR other_description IS NOT NULL)
);

CREATE INDEX idx_moderation_report_status_created
    ON moderation_report(status, created_at, id);
CREATE INDEX idx_moderation_report_target_account
    ON moderation_report(target_account_id, created_at);
CREATE INDEX idx_moderation_report_target_activity
    ON moderation_report(target_activity_id, created_at);

CREATE TABLE moderation_person_sanction (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL,
    source_report_id UUID NOT NULL,
    issued_by_admin_id UUID NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    lifted_by_admin_id UUID,
    lifted_at TIMESTAMP WITH TIME ZONE,
    lift_reason TEXT,
    CONSTRAINT fk_person_sanction_account FOREIGN KEY (account_id) REFERENCES account(id),
    CONSTRAINT fk_person_sanction_report FOREIGN KEY (source_report_id) REFERENCES moderation_report(id),
    CONSTRAINT fk_person_sanction_issuer FOREIGN KEY (issued_by_admin_id) REFERENCES account(id),
    CONSTRAINT fk_person_sanction_lifter FOREIGN KEY (lifted_by_admin_id) REFERENCES account(id),
    CONSTRAINT ck_person_sanction_lift CHECK (
        (active = TRUE AND lifted_by_admin_id IS NULL AND lifted_at IS NULL AND lift_reason IS NULL)
        OR (active = FALSE AND lifted_by_admin_id IS NOT NULL AND lifted_at IS NOT NULL AND lift_reason IS NOT NULL)
    )
);

CREATE INDEX idx_person_sanction_account_active
    ON moderation_person_sanction(account_id, active, issued_at);
