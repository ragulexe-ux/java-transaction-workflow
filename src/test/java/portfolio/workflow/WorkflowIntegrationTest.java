package portfolio.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class WorkflowIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate database;
    private static final String ALICE = "Bearer " + System.getenv("DEMO_ALICE_KEY");
    private static final String BOB = "Bearer " + System.getenv("DEMO_BOB_KEY");
    private static final String REVIEWER = "Bearer " + System.getenv("DEMO_REVIEWER_KEY");
    private static final String AUDITOR = "Bearer " + System.getenv("DEMO_AUDITOR_KEY");
    private static final String ITEM = """
        {"item":"Sample pencils","quantity":12,"purpose":"Training inventory"}
        """;

    @Test void createsAndReplaysIdempotentlyWithPayloadConflict() throws Exception {
        String key = UUID.randomUUID().toString();
        UUID id = id(create(ALICE, key, ITEM).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        create(ALICE, key, ITEM).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()));
        create(ALICE, key, ITEM.replace("12", "13")).andExpect(status().isConflict());
        create(BOB, key, ITEM).andExpect(status().isCreated()).andExpect(jsonPath("$.owner").value("bob"));
        assertThat(eventCount(id)).isEqualTo(1);
    }

    @Test void enforcesOwnershipAndRoleBoundaries() throws Exception {
        UUID id = newRequest();
        mvc.perform(get("/api/requests/" + id)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/requests/" + id).header("Authorization", BOB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/requests/" + id + "/history").header("Authorization", BOB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/requests/" + id).header("Authorization", AUDITOR)).andExpect(status().isOk());
        decision(id, ALICE, "APPROVED", "No").andExpect(status().isForbidden());
        decision(id, AUDITOR, "APPROVED", "No").andExpect(status().isForbidden());
        create(REVIEWER, UUID.randomUUID().toString(), ITEM).andExpect(status().isForbidden());
    }

    @Test void approvalIsTerminalAndAuditedExactlyOnce() throws Exception {
        UUID id = newRequest();
        decision(id, REVIEWER, "APPROVED", "Training requirement").andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.status").value("APPROVED"));
        decision(id, REVIEWER, "REJECTED", "Stale edit").andExpect(status().isConflict());
        mvc.perform(get("/api/requests/" + id + "/history").header("Authorization", ALICE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].eventType").value("CREATED"))
                .andExpect(jsonPath("$[1].eventType").value("APPROVED"))
                .andExpect(jsonPath("$[1].actor").value("reviewer"));
    }

    @Test void validatesMalformedInputs() throws Exception {
        create(ALICE, UUID.randomUUID().toString(), ITEM.replace("12", "0")).andExpect(status().isBadRequest());
        create(ALICE, "!", ITEM).andExpect(status().isBadRequest());
        decision(newRequest(), REVIEWER, "PENDING", "Invalid").andExpect(status().isBadRequest());
    }

    @Test void competingDecisionsCommitExactlyOneTransition() throws Exception {
        UUID id = newRequest();
        List<Integer> statuses = race(
                () -> decision(id, REVIEWER, "APPROVED", "Concurrent approval").andReturn().getResponse().getStatus(),
                () -> decision(id, REVIEWER, "REJECTED", "Concurrent rejection").andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(eventCount(id)).isEqualTo(2);
        assertThat(database.queryForObject("SELECT version FROM requisitions WHERE id=?", Integer.class, id)).isEqualTo(1);
    }

    @Test void concurrentIdenticalSubmissionsCreateOneRecord() throws Exception {
        String key = UUID.randomUUID().toString();
        List<Integer> statuses = race(
                () -> create(ALICE, key, ITEM).andReturn().getResponse().getStatus(),
                () -> create(ALICE, key, ITEM).andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactlyInAnyOrder(200, 201);
        assertThat(database.queryForObject("SELECT count(*) FROM requisitions WHERE owner_id='alice' AND idempotency_key=?", Long.class, key)).isEqualTo(1L);
        UUID id = database.queryForObject("SELECT id FROM requisitions WHERE owner_id='alice' AND idempotency_key=?", UUID.class, key);
        assertThat(eventCount(id)).isEqualTo(1);
    }

    @Test void auditFailureRollsBackPriorUpdate() throws Exception {
        UUID id = newRequest();
        database.execute("ALTER TABLE audit_events ADD CONSTRAINT simulate_write_failure CHECK (reason <> 'TEST-ROLLBACK')");
        try {
            decision(id, REVIEWER, "APPROVED", "TEST-ROLLBACK").andExpect(status().isServiceUnavailable());
            assertThat(database.queryForObject("SELECT status FROM requisitions WHERE id=?", String.class, id)).isEqualTo("PENDING");
            assertThat(database.queryForObject("SELECT version FROM requisitions WHERE id=?", Integer.class, id)).isZero();
            assertThat(eventCount(id)).isEqualTo(1);
        } finally {
            database.execute("ALTER TABLE audit_events DROP CONSTRAINT simulate_write_failure");
        }
        decision(id, REVIEWER, "REJECTED", "Retry after recovery").andExpect(status().isOk());
    }

    private UUID newRequest() throws Exception {
        return id(create(ALICE, UUID.randomUUID().toString(), ITEM).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private UUID id(String body) throws Exception {
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    private long eventCount(UUID id) {
        return database.queryForObject("SELECT count(*) FROM audit_events WHERE requisition_id=?", Long.class, id);
    }

    private ResultActions create(String actor, String key, String body) throws Exception {
        return mvc.perform(post("/api/requests").header("Authorization", actor)
                .header("Idempotency-Key", key).contentType("application/json").content(body));
    }

    private ResultActions decision(UUID id, String actor, String decision, String reason) throws Exception {
        return mvc.perform(post("/api/requests/" + id + "/decision").header("Authorization", actor)
                .contentType("application/json").content("""
                {"expectedVersion":0,"decision":"%s","reason":"%s"}
                """.formatted(decision, reason)));
    }

    private List<Integer> race(Callable<Integer> first, Callable<Integer> second) throws Exception {
        var gate = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> { gate.await(); return first.call(); });
            var b = executor.submit(() -> { gate.await(); return second.call(); });
            gate.countDown();
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }
}
