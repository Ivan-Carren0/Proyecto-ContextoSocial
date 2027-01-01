CREATE TABLE conversation (
    id UUID PRIMARY KEY,
    person_one_account_id UUID NOT NULL,
    person_two_account_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_conversation_person_one
        FOREIGN KEY (person_one_account_id)
        REFERENCES account (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_conversation_person_two
        FOREIGN KEY (person_two_account_id)
        REFERENCES account (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_conversation_distinct_people
        CHECK (person_one_account_id <> person_two_account_id),
    CONSTRAINT uq_conversation_participants
        UNIQUE (person_one_account_id, person_two_account_id)
);

CREATE INDEX ix_conversation_person_two
    ON conversation (person_two_account_id);

CREATE TABLE conversation_message (
    id UUID PRIMARY KEY,
    conversation_id UUID NOT NULL,
    sender_account_id UUID NOT NULL,
    message_body TEXT NOT NULL,
    sent_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT fk_conversation_message_conversation
        FOREIGN KEY (conversation_id)
        REFERENCES conversation (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_conversation_message_sender
        FOREIGN KEY (sender_account_id)
        REFERENCES account (id)
        ON DELETE CASCADE,
    CONSTRAINT ck_conversation_message_body
        CHECK (CHAR_LENGTH(message_body) > 0),
    CONSTRAINT ck_conversation_message_expiry
        CHECK (expires_at > sent_at)
);

CREATE INDEX ix_conversation_message_order
    ON conversation_message (conversation_id, sent_at DESC, id DESC);
CREATE INDEX ix_conversation_message_expiry
    ON conversation_message (expires_at);
CREATE INDEX ix_conversation_message_sender_time
    ON conversation_message (sender_account_id, sent_at);
