# Operations, security and deployment

## Configuration

Use a dedicated disposable PostgreSQL instance, not an existing business database. Create a fresh database with an owner role for local testing. Configuration via environment only:

| Environment | Purpose |
|---|---|
| DATABASE_URL | JDBC PostgreSQL URL e.g. jdbc:postgresql://127.0.0.1:5432/workflow |
| DATABASE_USER / DATABASE_PASSWORD | Disposable database access |
| DEMO_ALICE_KEY / DEMO_BOB_KEY / DEMO_REVIEWER_KEY / DEMO_AUDITOR_KEY | Four independent random values, 24+ chars; requester A/B, reviewer, auditor |
| APP_PORT | Optional local port (default 8080) |

For Bash test environments with OpenSSL installed, generate each key independently, e.g. `export DEMO_ALICE_KEY="$(openssl rand -hex 32)"`. Do not persist keys in shell history or commit an environment file. CI contains intentionally fictional throwaway values scoped to a disposable service.

The bind is loopback only. There are no default demo keys; authentication rejects invalid bearer keys. No browser session or cookie authentication is configured. Production identity must use reviewed OIDC/OAuth2 (JWT verification, issuer, audience, expiration, role mapping, revocation), not the demonstration static key filter. TLS, network policy, rate limits, request limits, secrets manager, tenant separation, audit retention, external immutable audit export and security review are mandatory before deployment. Audit entries contain fictional purpose and reason fields; never enter private information.

## Deployment discipline

1. Select exact reviewed commit and require successful Java qualification.
2. Build and retain artifact; calculate SHA-256 separately from source SHA.
3. Restore a backup into disposable PostgreSQL and apply migrations there; test health, access denial and complete workflow.
4. For an authorised future release, use separate migration credentials and least-privilege runtime database role. Review migration compatibility and secrets first.
5. Bind locally by default. Do not expose the demo publicly. Monitor health, HTTP status and latency externally without logging payloads or authorization headers.
6. Roll back application to previous verified artifact only if database schema remains backward-compatible. Otherwise stop writes and follow tested restore/forward-fix procedure; never blindly revert database schema.

## Incident / observability

Actuator health provides UP/DOWN without details; container or process logs and database connection status are operational signals. A 409 is an expected application conflict, not a server failure. A 503 from persistence is a potential uncommitted request; re-read known request, check key and retry only after database recovery. Track HTTP 5xx, latency, connection pool saturation and conflict rate in future metrics integration; this repo does not claim a configured production monitoring backend. Preserve audit data and capture deployment artifact digest.
