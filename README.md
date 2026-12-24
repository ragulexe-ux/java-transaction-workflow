# ProcureGuard | Java transaction workflow

[![Java qualification](https://github.com/ragulexe-ux/java-transaction-workflow/actions/workflows/ci.yml/badge.svg)](https://github.com/ragulexe-ux/java-transaction-workflow/actions/workflows/ci.yml)

**A synthetic, auditable procurement approval API demonstrating Java 21, Spring Boot, PostgreSQL and transactional engineering.** No real customers, organisations, purchasing, payments or production deployments are involved.

## What an engineering reviewer can inspect

| Concern | Implementation |
|---|---|
| API and identity boundaries | Spring Security, explicit bearer header, requester ownership, reviewer-only decisions, read-only auditor |
| Correctness | PostgreSQL unique constraint for idempotency, transactional locking and optimistic version check, atomic audit event |
| Reliability | Concurrent request/decision tests and injected database constraint failure with rollback verification |
| Delivery | Flyway migration, Maven executable JAR, GitHub Actions against actual PostgreSQL, packaged HTTP smoke |
| Design decisions | [Architecture, ERD and sequence](docs/BLUEPRINT.md), [quality plan and requirements](docs/QUALITY.md), [operations and limits](docs/OPERATIONS.md) |

### Workflow

```mermaid
flowchart LR
 A[Requester submits] --> B{Same owner and key?}
 B -->|New| C[Pending + created event]
 B -->|Same payload| D[Return existing record]
 B -->|Different payload| E[409 Conflict]
 C --> F{Reviewer decision}
 F --> G[Approved + audit]
 F --> H[Rejected + audit]
 F -->|Stale version| E
 F -->|Database failure| I[Rollback to pending]
```

### Run locally

Requires Java 21, Maven 3.9+, and a **disposable PostgreSQL 16** database you control. Run only on loopback. Set the seven environment variables listed in [operations](docs/OPERATIONS.md), including four distinct, random demo keys. Do not use production credentials.

```bash
mvn clean verify
java -jar target/procureguard-1.0.0.jar
curl --fail http://127.0.0.1:8080/actuator/health
```

From a second shell with the same demo variables:
```bash
curl -i -X POST http://127.0.0.1:8080/api/requests \
  -H "Authorization: Bearer $DEMO_ALICE_KEY" \
  -H "Idempotency-Key: fictitious-request-01" \
  -H 'Content-Type: application/json' \
  -d '{"item":"Training materials","quantity":12,"purpose":"Classroom exercise"}'
```
The response is HTTP 201 for creation, 200 for identical retries (current state), 409 for a reused key with different inputs. Copy the returned UUID into the following examples.

```bash
id='<returned UUID>'
curl -i -X POST "http://127.0.0.1:8080/api/requests/$id/decision" \
  -H "Authorization: Bearer $DEMO_REVIEWER_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"expectedVersion":0,"decision":"APPROVED","reason":"Training requirement"}'
curl -i "http://127.0.0.1:8080/api/requests/$id/history" \
  -H "Authorization: Bearer $DEMO_AUDITOR_KEY"
```

The API is deliberately narrow. It is a portfolio exercise, not a complete procurement product or a production security solution. The public source is for review; no additional licence is granted.
