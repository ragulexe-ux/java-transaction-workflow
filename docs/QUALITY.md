# Methodology and verification

Development sequence: define invariants and failure cases; choose the smallest appropriate architecture; create versioned schema; implement boundary checks and transaction; exercise production-equivalent PostgreSQL; validate packaged executable and report exact CI result.

| ID | Acceptance criterion | Evidence |
|---|---|---|
| R1 | Valid submission creates pending request and audit | createsAndReplaysIdempotentlyWithPayloadConflict |
| R2 | Identical retry creates no extra record; changed payload 409 | createsAndReplaysIdempotentlyWithPayloadConflict |
| R3 | Unauthorized 401, ownership hidden with 404; non-reviewer cannot decide | enforcesOwnershipAndRoleBoundaries |
| R4 | Exactly one terminal decision with audit; stale response 409 | approvalIsTerminalAndAuditedExactlyOnce |
| R5 | Invalid key, quantity or decision rejected | validatesMalformedInputs |
| R6 | Racing terminal decisions produce one 200 and one 409 | competingDecisionsCommitExactlyOneTransition |
| R7 | Racing identical creates produce one 201 and one 200 | concurrentIdenticalSubmissionsCreateOneRecord |
| R8 | Audit SQL failure rolls back both state and version; recovery succeeds | auditFailureRollsBackPriorUpdate |
| R9 | Packaged server reaches database, serves authenticated endpoints | scripts/smoke.sh |

Tests are Spring integration tests with the actual PostgreSQL engine and Flyway schema, not mocked SQL. R8 temporarily installs a synthetic failing check constraint in the disposable test database and restores it in finally. Test fixtures are invented and independent, with UUID idempotency keys.

Definition of done: executable jar builds; all integration tests and HTTP smoke pass for the exact commit; no production data or credentials enter the repository. No security certification, performance claim, browser/UI test or production deployment is asserted.
