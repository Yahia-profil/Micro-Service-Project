package com.ticketflow.auditservice;

import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class AuditConsumer {
    private final AuditRepository entries;
    private final JsonMapper json;

    AuditConsumer(AuditRepository entries, JsonMapper json) {
        this.entries = entries;
        this.json = json;
    }

    @KafkaListener(topicPattern = "ticketflow\\..*", groupId = "audit-service")
    void consume(ConsumerRecord<String, String> record) {
        if (record.value() == null || record.topic().equals("ticketflow.booking.status")) {
            return;
        }

        JsonNode envelope = json.readTree(record.value());
        AuditEntry entry = new AuditEntry();
        entry.eventId = UUID.fromString(requiredText(envelope, "eventId"));
        if (entries.existsByEventId(entry.eventId)) {
            return;
        }
        entry.type = requiredText(envelope, "eventType");
        entry.occurredAt = Instant.parse(requiredText(envelope, "occurredAt"));
        entry.eventVersion = envelope.path("eventVersion").asInt();
        JsonNode payload = envelope.path("payload");
        if (entry.eventVersion < 1 || !payload.isObject()) {
            throw new IllegalArgumentException("Expected a versioned event with an object payload");
        }
        entry.payload = payload.toString();
        entry.entityType = record.topic().split("\\.", 3)[1];
        JsonNode entityId = payload.path(entry.entityType + "Id");
        entry.entityId = entityId.isIntegralNumber() || entityId.isTextual()
                ? entityId.asString() : record.key();
        if (entry.entityId == null || entry.entityId.isBlank()) {
            throw new IllegalArgumentException("Expected an entity identifier or Kafka key");
        }

        try {
            entries.saveAndFlush(entry);
        } catch (DataIntegrityViolationException exception) {
            if (!entries.existsByEventId(entry.eventId)) {
                throw exception;
            }
        }
    }

    private String requiredText(JsonNode envelope, String field) {
        JsonNode value = envelope.path(field);
        if (!value.isTextual() || value.asString().isBlank()) {
            throw new IllegalArgumentException("Invalid event field: " + field);
        }
        return value.asString();
    }
}
