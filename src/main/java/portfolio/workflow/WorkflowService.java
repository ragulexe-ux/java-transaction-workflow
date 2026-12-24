package portfolio.workflow;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
class WorkflowService {
    record Requisition(UUID id, String owner, String item, int quantity, String purpose,
                       String status, int version, OffsetDateTime createdAt) {}
    record Event(long eventId, String actor, String eventType, String reason,
                 int version, OffsetDateTime occurredAt) {}
    record Creation(Requisition request, boolean created) {}

    private static final RowMapper<Requisition> REQUEST = (rs, index) -> new Requisition(
            rs.getObject("id", UUID.class), rs.getString("owner_id"), rs.getString("item"),
            rs.getInt("quantity"), rs.getString("purpose"), rs.getString("status"),
            rs.getInt("version"), rs.getObject("created_at", OffsetDateTime.class));
    private final JdbcTemplate database;

    WorkflowService(JdbcTemplate database) {
        this.database = database;
    }

    @Transactional
    public Creation create(String owner, String key, String item, int quantity, String purpose) {
        UUID id = UUID.randomUUID();
        int inserted = database.update("""
            INSERT INTO requisitions(id, owner_id, idempotency_key, item, quantity, purpose, status)
            VALUES (?, ?, ?, ?, ?, ?, 'PENDING')
            ON CONFLICT (owner_id, idempotency_key) DO NOTHING
            """, id, owner, key, item, quantity, purpose);
        if (inserted == 1) {
            append(id, owner, "CREATED", "", 0);
            return new Creation(require(id), true);
        }
        // A concurrent creator commits before ON CONFLICT returns. A new READ COMMITTED
        // statement then sees that row, preserving at-most-once creation even under retries.
        Requisition current = database.query("""
            SELECT * FROM requisitions WHERE owner_id = ? AND idempotency_key = ?
            """, REQUEST, owner, key).getFirst();
        if (!current.item().equals(item) || current.quantity() != quantity || !current.purpose().equals(purpose)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key reused with different input");
        }
        return new Creation(current, false);
    }

    @Transactional
    public Requisition decide(UUID id, String actor, int version, String decision, String reason) {
        Requisition current = database.query("SELECT * FROM requisitions WHERE id = ? FOR UPDATE", REQUEST, id)
                .stream().findFirst().orElseThrow(WorkflowService::notFound);
        if (current.owner().equals(actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Self approval prohibited");
        }
        if (!current.status().equals("PENDING") || current.version() != version) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Request state/version changed");
        }
        int updated = database.update("""
            UPDATE requisitions SET status = ?, version = version + 1 WHERE id = ? AND version = ?
            """, decision, id, version);
        if (updated != 1) throw new IllegalStateException("Invariant violated: locked version changed");
        append(id, actor, decision, reason, version + 1);
        return require(id);
    }

    @Transactional(readOnly = true)
    public Requisition read(UUID id, String actor, boolean readAll) {
        Requisition request = require(id);
        if (!readAll && !request.owner().equals(actor)) throw notFound();
        return request;
    }

    @Transactional(readOnly = true)
    public List<Event> history(UUID id, String actor, boolean readAll) {
        read(id, actor, readAll);
        return database.query("""
            SELECT * FROM audit_events WHERE requisition_id = ? ORDER BY event_id
            """, (rs, index) -> new Event(rs.getLong("event_id"), rs.getString("actor_id"),
                rs.getString("event_type"), rs.getString("reason"), rs.getInt("workflow_version"),
                rs.getObject("occurred_at", OffsetDateTime.class)), id);
    }

    private void append(UUID id, String actor, String event, String reason, int version) {
        database.update("""
            INSERT INTO audit_events(requisition_id, actor_id, event_type, reason, workflow_version)
            VALUES (?, ?, ?, ?, ?)
            """, id, actor, event, reason, version);
    }

    private Requisition require(UUID id) {
        return database.query("SELECT * FROM requisitions WHERE id = ?", REQUEST, id)
                .stream().findFirst().orElseThrow(WorkflowService::notFound);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found");
    }
}
