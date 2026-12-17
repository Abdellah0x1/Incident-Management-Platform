INSERT INTO sla_rules (severity, response_minutes, resolution_minutes, warning_percent, created_at) VALUES
    ('CRITICAL', 15, 60, 75, now()),
    ('HIGH', 30, 240, 75, now()),
    ('MEDIUM', 120, 1440, 75, now()),
    ('LOW', 480, 4320, 75, now());
