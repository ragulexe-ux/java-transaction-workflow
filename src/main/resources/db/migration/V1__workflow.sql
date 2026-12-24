CREATE TABLE requisitions (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(80) NOT NULL,
    idempotency_key VARCHAR(80) NOT NULL,
    item VARCHAR(160) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity BETWEEN 1 AND 10000),
    purpose VARCHAR(500) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    version INTEGER NOT NULL DEFAULT 0 CHECK (version >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (owner_id, idempotency_key)
);

CREATE TABLE audit_events (
    event_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    requisition_id UUID NOT NULL REFERENCES requisitions(id),
    actor_id VARCHAR(80) NOT NULL,
    event_type VARCHAR(16) NOT NULL CHECK (event_type IN ('CREATED', 'APPROVED', 'REJECTED')),
    reason VARCHAR(500) NOT NULL,
    workflow_version INTEGER NOT NULL CHECK (workflow_version >= 0),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (requisition_id, workflow_version)
);
CREATE INDEX audit_request_idx ON audit_events(requisition_id, event_id);
