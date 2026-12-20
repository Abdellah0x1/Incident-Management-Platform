-- Existing services stay unmapped until an administrator verifies the owner.
ALTER TABLE services
    ADD COLUMN owner_team_id BIGINT REFERENCES teams(id) ON DELETE RESTRICT;

CREATE TABLE service_support_teams (
    service_id BIGINT NOT NULL REFERENCES services(id) ON DELETE CASCADE,
    team_id BIGINT NOT NULL REFERENCES teams(id) ON DELETE RESTRICT,
    PRIMARY KEY (service_id, team_id)
);

CREATE INDEX idx_services_owner_team ON services(owner_team_id);
CREATE INDEX idx_service_support_teams_team ON service_support_teams(team_id, service_id);
