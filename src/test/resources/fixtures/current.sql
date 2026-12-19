-- IDs are outside the generated range for this small fixture. Passwords are
-- disabled until the HTTP suite encodes its synthetic login password.
INSERT INTO users (id, username, email, password, role, platform_role, created_at) VALUES
    (101, 'employee', 'employee@example.test', '!', 'VIEWER', 'USER', now()),
    (102, 'dual', 'dual@example.test', '!', 'INCIDENT_MANAGER', 'USER', now()),
    (103, 'operator', 'operator@example.test', '!', 'ADMIN', 'ADMIN', now()),
    (104, 'legacy', 'legacy@example.test', '!', 'VIEWER', 'USER', now()),
    (105, 'support', 'support@example.test', '!', 'INCIDENT_MANAGER', 'USER', now()),
    (106, 'orders', 'orders@example.test', '!', 'INCIDENT_MANAGER', 'USER', now());

INSERT INTO teams (id, name, created_at) VALUES
    (201, 'Payments', now()), (202, 'Orders', now()), (203, 'Infrastructure', now());

-- Explicit test grants following review by operator 103.
INSERT INTO user_teams (user_id, team_id, team_role, changed_by) VALUES
    (101, 202, 'OBSERVER', 103),
    (102, 201, 'TEAM_LEAD', 103),
    (102, 202, 'OBSERVER', 103),
    (105, 203, 'RESPONDER', 103),
    (106, 202, 'TEAM_LEAD', 103);

INSERT INTO services (id, title, description, status, created_at) VALUES
    (301, 'Payment API', 'Payment processing', 'DEGRADED', now()),
    (302, 'Order API', 'Order processing', 'OPERATIONAL', now());

INSERT INTO incidents (id, title, description, severity, status, created_at, created_by, service_id) VALUES
    (401, 'Checkout timeout', 'Card payment is slow', 'HIGH', 'OPEN', now(), 102, 301),
    (402, 'Legacy report', 'No service identified', 'LOW', 'OPEN', now(), 104, NULL);

INSERT INTO comments (id, content, author_id, incident_id, created_at)
VALUES (501, 'Private investigation note', 102, 401, now());

INSERT INTO attachments (id, file_name, file_url, file_size, content_type, uploaded_by, incident_id, uploaded_at)
VALUES (601, 'trace.txt', 'fixtures/trace', 14, 'text/plain', 102, 401, now());
