package portfolio.workflow;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.util.List;
import java.util.UUID;

@Validated
@RestController
@RequestMapping("/api/requests")
class WorkflowController {
    record CreateInput(@NotBlank @Size(max = 160) String item,
        @NotNull @Min(1) @Max(10000) Integer quantity, @NotBlank @Size(max = 500) String purpose) {}
    record DecisionInput(@NotNull @Min(0) Integer expectedVersion,
        @NotNull @Pattern(regexp = "APPROVED|REJECTED") String decision,
        @NotBlank @Size(max = 500) String reason) {}

    private final WorkflowService workflow;

    WorkflowController(WorkflowService workflow) {
        this.workflow = workflow;
    }

    @PostMapping
    public ResponseEntity<WorkflowService.Requisition> submit(Authentication actor,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[A-Za-z0-9._-]{8,80}") String key,
            @Valid @RequestBody CreateInput input) {
        var result = workflow.create(actor.getName(), key, input.item().strip(), input.quantity(), input.purpose().strip());
        URI location = URI.create("/api/requests/" + result.request().id());
        return result.created() ? ResponseEntity.created(location).body(result.request())
                : ResponseEntity.ok().location(location).body(result.request());
    }

    @PostMapping("/{id}/decision")
    public WorkflowService.Requisition decide(Authentication actor, @PathVariable UUID id,
            @Valid @RequestBody DecisionInput input) {
        return workflow.decide(id, actor.getName(), input.expectedVersion(), input.decision(), input.reason().strip());
    }

    @GetMapping("/{id}")
    public WorkflowService.Requisition read(Authentication actor, @PathVariable UUID id) {
        return workflow.read(id, actor.getName(), readAll(actor));
    }

    @GetMapping("/{id}/history")
    public List<WorkflowService.Event> history(Authentication actor, @PathVariable UUID id) {
        return workflow.history(id, actor.getName(), readAll(actor));
    }

    private boolean readAll(Authentication actor) {
        return actor.getAuthorities().stream().anyMatch(role ->
                role.getAuthority().equals("ROLE_REVIEWER") || role.getAuthority().equals("ROLE_AUDITOR"));
    }
}
