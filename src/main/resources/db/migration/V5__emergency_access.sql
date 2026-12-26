CREATE TABLE emergency_grants (
    id UUID PRIMARY KEY,
    actor_id BIGINT NOT NULL,
    generation BIGINT NOT NULL CHECK (generation >= 0),
    target_type TEXT NOT NULL CHECK (target_type IN ('INCIDENT','SERVICE')),
    target_id BIGINT NOT NULL CHECK (target_id > 0),
    action TEXT NOT NULL CHECK (action IN (
        'CREATE','EDIT','ASSIGN','CHANGE_SEVERITY','COMMENT','UPLOAD_ATTACHMENT',
        'ACKNOWLEDGE','INVESTIGATE','RESOLVE','REOPEN','CLOSE',
        'READ_COMMENTS','READ_ATTACHMENTS','DOWNLOAD_ATTACHMENT','READ_AUDIT')),
    source_status TEXT,
    service_id BIGINT NOT NULL,
    assignee_id BIGINT CHECK (assignee_id > 0),
    severity TEXT,
    attachment_id BIGINT CHECK (attachment_id > 0),
    page_number INTEGER CHECK (page_number >= 0),
    page_size INTEGER CHECK (page_size BETWEEN 1 AND 50),
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL CHECK (expires_at > issued_at),
    changed_at TIMESTAMPTZ NOT NULL,
    state TEXT NOT NULL CHECK (state IN ('ISSUED','CLAIMED','SUCCEEDED','FAILED','EXPIRED')),
    CHECK ((action = 'CREATE') = (target_type = 'SERVICE')),
    CHECK (action <> 'CREATE' OR target_id = service_id),
    CHECK ((action = 'CREATE') = (source_status IS NULL)),
    CHECK (assignee_id IS NULL OR action IN ('CREATE','ASSIGN')),
    CHECK ((action IN ('CREATE','CHANGE_SEVERITY')) = (severity IS NOT NULL)),
    CHECK ((action = 'DOWNLOAD_ATTACHMENT') = (attachment_id IS NOT NULL)),
    CHECK ((page_number IS NULL) = (page_size IS NULL)),
    CHECK ((action IN ('READ_COMMENTS','READ_ATTACHMENTS','READ_AUDIT')) = (page_number IS NOT NULL))
);

CREATE INDEX emergency_pending ON emergency_grants(expires_at) WHERE state = 'ISSUED';
CREATE INDEX emergency_claimed ON emergency_grants(changed_at) WHERE state = 'CLAIMED';

-- Historical identifiers must survive account and resource removal.
CREATE TABLE emergency_audit_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    grant_id UUID REFERENCES emergency_grants(id),
    actor_id BIGINT NOT NULL,
    target_type TEXT NOT NULL,
    target_id BIGINT NOT NULL,
    action TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    event TEXT NOT NULL CHECK (event IN ('ISSUED','ATTEMPTED','DENIED','SUCCEEDED','FAILED','EXPIRED')),
    reason VARCHAR(500),
    result_id BIGINT,
    CHECK (grant_id IS NOT NULL OR event = 'DENIED'),
    CHECK ((event = 'ISSUED') = (reason IS NOT NULL)),
    CHECK (reason IS NULL OR length(btrim(reason)) > 0)
);

CREATE UNIQUE INDEX emergency_event_once ON emergency_audit_events(grant_id, event) WHERE event <> 'DENIED';
CREATE UNIQUE INDEX emergency_terminal_once ON emergency_audit_events(grant_id)
    WHERE event IN ('SUCCEEDED','FAILED','EXPIRED');
CREATE INDEX emergency_history ON emergency_audit_events(occurred_at DESC, id DESC);

CREATE FUNCTION protect_emergency_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Emergency history is append-only' USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER emergency_history_immutable BEFORE UPDATE OR DELETE OR TRUNCATE
    ON emergency_audit_events FOR EACH STATEMENT EXECUTE FUNCTION protect_emergency_history();
