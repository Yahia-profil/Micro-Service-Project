package com.ticketflow.auditservice;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/audit")
class AuditController {
    record Entry(UUID eventId, String type, String entityType, String entityId, int eventVersion,
                 JsonNode payload, Instant occurredAt) {}

    private final AuditRepository entries;
    private final JsonMapper json;

    AuditController(AuditRepository entries, JsonMapper json) {
        this.entries = entries;
        this.json = json;
    }

    @GetMapping
    List<Entry> search(@RequestParam(required = false) String entityType,
                       @RequestParam(required = false) String entityId,
                       @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return entries.search(entityType, entityId, PageRequest.of(0, limit)).stream()
                .map(e -> new Entry(e.eventId, e.type, e.entityType, e.entityId, e.eventVersion,
                        json.readTree(e.payload), e.occurredAt)).toList();
    }
}
