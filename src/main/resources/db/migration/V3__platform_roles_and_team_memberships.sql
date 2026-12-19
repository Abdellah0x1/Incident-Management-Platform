-- Fail closed if production data contains a role outside the V1 contract.
DO $$
DECLARE
    unknown_roles text;
BEGIN
    SELECT string_agg(DISTINCT role, ', ') INTO unknown_roles
    FROM users WHERE role NOT IN ('ADMIN', 'INCIDENT_MANAGER', 'VIEWER');
    IF unknown_roles IS NOT NULL THEN
        RAISE EXCEPTION 'Unrecognized legacy roles: %', unknown_roles;
    END IF;
END $$;

ALTER TABLE users ADD COLUMN platform_role VARCHAR(16) NOT NULL DEFAULT 'USER'
    CHECK (platform_role IN ('USER', 'ADMIN'));
UPDATE users SET platform_role = 'ADMIN' WHERE role = 'ADMIN';

-- Keep the original (user_id, team_id) PK and foreign keys. Only the
-- backfill uses an implicit observer role. New writes must choose a role.
ALTER TABLE user_teams
    ADD COLUMN team_role VARCHAR(16) NOT NULL DEFAULT 'OBSERVER'
        CHECK (team_role IN ('OBSERVER', 'RESPONDER', 'TEAM_LEAD')),
    ADD COLUMN changed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN changed_by BIGINT REFERENCES users(id);
ALTER TABLE user_teams ALTER COLUMN team_role DROP DEFAULT;
CREATE INDEX idx_user_teams_team_user ON user_teams (team_id, user_id);
