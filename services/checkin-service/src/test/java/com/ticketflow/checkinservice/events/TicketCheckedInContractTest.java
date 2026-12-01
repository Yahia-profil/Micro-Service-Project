package com.ticketflow.checkinservice.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.checkinservice.entities.CheckIn;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

/**
 * Producer contract: the JSON published on {@code ticketflow.ticket.checked-in} follows
 * contracts/events/envelope.schema.json (eventId UUID, eventType, eventVersion >= 1, occurredAt,
 * payload object; bookingId = Kafka key) and carries no personal data.
 */
@SpringBootTest
class TicketCheckedInContractTest {

    @Autowired
    JsonMapper json;

    @Test
    @SuppressWarnings("unchecked")
    void theCheckedInMessageFollowsTheCommonEnvelope() {
        CheckIn entry = new CheckIn("TKT-7KQ2-M9XD-4HPA", 42L, 7L, "A1", Instant.parse("2026-11-20T19:30:00Z"));

        Map<String, Object> message = json.readValue(json.writeValueAsString(TicketCheckedInEvent.of(entry)), Map.class);

        assertThat(message).containsKeys("eventId", "eventType", "eventVersion", "occurredAt", "bookingId", "payload");
        assertThat((String) message.get("eventId"))
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        assertThat(message.get("eventType")).isEqualTo("TicketCheckedIn");
        assertThat(message.get("eventVersion")).isEqualTo(1);
        assertThat((String) message.get("occurredAt")).endsWith("Z");
        assertThat(message.get("bookingId")).isEqualTo(42);
        assertThat((Map<String, Object>) message.get("payload"))
                .containsEntry("eventId", 7)
                .containsEntry("ticketCode", "TKT-7KQ2-M9XD-4HPA")
                .containsEntry("gate", "A1")
                .containsEntry("checkedInAt", "2026-11-20T19:30:00Z")
                .doesNotContainKeys("qrPayload", "customerId");
    }
}
