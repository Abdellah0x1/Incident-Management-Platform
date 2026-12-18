ALTER TABLE users
    ADD COLUMN account_state VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
        CHECK (account_state IN ('ACTIVE', 'INACTIVE')),
    ADD COLUMN session_generation BIGINT NOT NULL DEFAULT 0
        CHECK (session_generation >= 0);
