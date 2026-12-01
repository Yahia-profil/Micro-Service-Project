package com.ticketflow.ticketservice.contracts;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.events.BookingCancelledListener;
import com.ticketflow.ticketservice.events.BookingConfirmedListener;
import com.ticketflow.ticketservice.events.TicketIssuedEvent;
import com.ticketflow.ticketservice.repos.TicketRepo;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contracts of ticket-service's messages, checked against contracts/events/envelope.schema.json
 * (required: eventId UUID, eventType, eventVersion >= 1, occurredAt, payload object; bookingId = key).
 * <ul>
 *   <li>consumer: a full {@code ticketflow.booking.confirmed} message, with fields ticket-service does not
 *       use, is accepted (payload PROPOSED until contracts/events/ticketflow.booking.confirmed.json exists);</li>
 *   <li>consumer: a full {@code ticketflow.booking.cancelled} message is accepted whatever its payload
 *       (ticket-service only reads the envelope's bookingId);</li>
 *   <li>producer: the JSON published on {@code ticketflow.ticket.issued} has the envelope's required fields.</li>
 * </ul>
 */
@SpringBootTest
class BookingConfirmedContractTest {

    static final String BOOKING_CONFIRMED = """
            {
              "eventId": "7f1c2e9a-3b5d-4c8e-9f00-1a2b3c4d5e6f",
              "eventType": "BookingConfirmed",
              "eventVersion": 1,
              "occurredAt": "2026-11-15T12:00:00Z",
              "correlationId": "c-123",
              "bookingId": 500,
              "payload": {
                "bookingId": 500,
                "eventId": 7,
                "customerId": 42,
                "quantity": 2,
                "totalAmount": 300.00,
                "status": "CONFIRMED"
              }
            }
            """;

    @Autowired
    BookingConfirmedListener listener;

    @Autowired
    TicketRepo tickets;

    static final String BOOKING_CANCELLED = """
            {
              "eventId": "8a2d3f0b-4c6e-4d9f-a011-2b3c4d5e6f70",
              "eventType": "BookingCancelled",
              "eventVersion": 1,
              "occurredAt": "2026-11-16T09:00:00Z",
              "correlationId": "c-124",
              "bookingId": 502,
              "payload": { "bookingId": 502, "reason": "customer request", "previousStatus": "CONFIRMED" }
            }
            """;

    @Autowired
    JsonMapper json;

    @Autowired
    BookingCancelledListener cancellations;

    @Test
    void theFullBookingConfirmedMessageIsAcceptedAndUnknownFieldsAreIgnored() {
        assertThat(listener.handle(BOOKING_CONFIRMED)).isPresent();

        Ticket ticket = tickets.findByBookingId(500L).orElseThrow();
        assertThat(ticket.getEventId()).isEqualTo(7L);
        assertThat(ticket.getCustomerId()).isEqualTo(42L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theTicketIssuedMessageFollowsTheCommonEnvelope() {
        Ticket ticket = new Ticket(501L, 7L, 42L, "TKT-AAAA-BBBB-CCCC", "TF1.x.y",
                java.time.Instant.parse("2026-11-15T12:00:00Z"));

        Map<String, Object> message = json.readValue(json.writeValueAsString(TicketIssuedEvent.of(ticket)), Map.class);

        assertThat(message).containsKeys("eventId", "eventType", "eventVersion", "occurredAt", "bookingId", "payload");
        assertThat((String) message.get("eventId")).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        assertThat(message.get("eventType")).isEqualTo("TicketIssued");
        assertThat(message.get("eventVersion")).isEqualTo(1);
        assertThat((String) message.get("occurredAt")).endsWith("Z");
        assertThat(message.get("bookingId")).isEqualTo(501);
        assertThat((Map<String, Object>) message.get("payload"))
                .containsEntry("eventId", 7)
                .containsEntry("customerId", 42)
                .containsEntry("ticketCode", "TKT-AAAA-BBBB-CCCC")
                .containsEntry("issuedAt", "2026-11-15T12:00:00Z")
                .doesNotContainKey("qrPayload");
    }

    @Test
    void theFullBookingCancelledMessageIsAccepted() {
        assertThat(cancellations.handle(BOOKING_CANCELLED))
                .hasValueSatisfying(result -> assertThat(result.bookingId()).isEqualTo(502L));
    }
}
