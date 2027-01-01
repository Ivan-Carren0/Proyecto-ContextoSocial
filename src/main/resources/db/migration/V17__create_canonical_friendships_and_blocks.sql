CREATE TABLE friendship (
    id UUID PRIMARY KEY,
    person_one_account_id UUID NOT NULL,
    person_two_account_id UUID NOT NULL,
    requested_by_account_id UUID NOT NULL,
    state VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    accepted_at TIMESTAMP WITH TIME ZONE,
    ended_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_friendship_person_one FOREIGN KEY (person_one_account_id)
        REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT fk_friendship_person_two FOREIGN KEY (person_two_account_id)
        REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT fk_friendship_requested_by FOREIGN KEY (requested_by_account_id)
        REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT uq_friendship_people UNIQUE (person_one_account_id, person_two_account_id),
    CONSTRAINT ck_friendship_distinct_people CHECK (person_one_account_id <> person_two_account_id),
    CONSTRAINT ck_friendship_requester_is_participant CHECK (
        requested_by_account_id = person_one_account_id OR requested_by_account_id = person_two_account_id
    ),
    CONSTRAINT ck_friendship_state CHECK (state IN ('PENDING', 'ACTIVE', 'DECLINED', 'ENDED')),
    CONSTRAINT ck_friendship_timestamps CHECK (
        (state = 'ACTIVE' AND accepted_at IS NOT NULL AND ended_at IS NULL)
        OR (state = 'ENDED' AND accepted_at IS NOT NULL AND ended_at IS NOT NULL)
        OR (state IN ('PENDING', 'DECLINED') AND accepted_at IS NULL AND ended_at IS NULL)
    )
);

CREATE INDEX idx_friendship_person_one_state
    ON friendship (person_one_account_id, state);
CREATE INDEX idx_friendship_person_two_state
    ON friendship (person_two_account_id, state);

CREATE TABLE account_block (
    id UUID PRIMARY KEY,
    blocker_account_id UUID NOT NULL,
    blocked_account_id UUID NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    unblocked_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_account_block_blocker FOREIGN KEY (blocker_account_id)
        REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT fk_account_block_blocked FOREIGN KEY (blocked_account_id)
        REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT uq_account_block_pair UNIQUE (blocker_account_id, blocked_account_id),
    CONSTRAINT ck_account_block_distinct_accounts CHECK (blocker_account_id <> blocked_account_id),
    CONSTRAINT ck_account_block_timestamps CHECK (
        (active = TRUE AND unblocked_at IS NULL)
        OR (active = FALSE AND unblocked_at IS NOT NULL)
    )
);

CREATE INDEX idx_account_block_blocker_active
    ON account_block (blocker_account_id, active);
