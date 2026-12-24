# Engineering blueprint

## Architecture

```mermaid
flowchart TB
  subgraph LocalClient[Local API client]
    U[Requester / reviewer / auditor]
  end
  U -->|Bearer header + JSON| K[Spring Security filter]
  K --> C[REST controller / Bean Validation]
  C --> S[Transactional workflow service]
  S -->|Parameterized SQL| DB[(PostgreSQL 16)]
  M[Flyway migration] --> DB
  H[Actuator health] --> DB
```

A modular monolith is the smallest architecture that preserves the business transaction boundary. A split into distributed request and audit services would introduce consistency risk without a demonstrated workload requirement. SQL is explicit, and controllers remain free of database writes.

## Data model

```mermaid
erDiagram
  REQUISITIONS ||--o{ AUDIT_EVENTS : records
  REQUISITIONS {
    uuid id PK
    string owner_id
    string idempotency_key
    string item
    integer quantity
    string purpose
    string status
    integer version
    timestamp created_at
  }
  AUDIT_EVENTS {
    bigint event_id PK
    uuid requisition_id FK
    string actor_id
    string event_type
    string reason
    integer workflow_version
    timestamp occurred_at
  }
```

The unique pairs (owner_id, idempotency_key) and (requisition_id, workflow_version) are database invariants. Version zero denotes creation. Version one denotes exactly one terminal decision. Event order uses the generated identity. The application offers no update or delete API for audit rows; a privileged database operator could still change them.

## Decision transaction

```mermaid
sequenceDiagram
  participant Client as Reviewer
  participant API as Spring REST
  participant Tx as WorkflowService
  participant DB as PostgreSQL
  Client->>API: POST decision(expectedVersion=0)
  API->>Tx: Verified reviewer identity
  Tx->>DB: BEGIN; SELECT FOR UPDATE
  alt Pending and version matches
    Tx->>DB: UPDATE with expected version
    Tx->>DB: INSERT audit row
    alt Audit persisted
      Tx->>DB: COMMIT
      API-->>Client: 200, version=1
    else Database failure
      Tx->>DB: ROLLBACK
      API-->>Client: 503
    end
  else Already decided or stale
    Tx->>DB: ROLLBACK
    API-->>Client: 409
  end
```

## Explicit tradeoffs

- Retain PostgreSQL default READ COMMITTED; unique-index conflict handling waits for concurrent creation, and a new SQL statement can observe the winning row. API returns the current object on retries rather than storing the original HTTP body.
- Lock only the affected requisition; do not call external services under the lock. Optimistic version also prevents stale requests. Reviewer must re-read on 409.
- Exact-once network transport is not promised. At-most-once creation and terminal decision are enforced within the database; after an ambiguous failure a client reads state before retrying.
- Availability and observability are local-demo scope, not an SLA or capacity promise.
