package com.ticketflow.ticketservice.events;

import com.ticketflow.ticketservice.entities.Ticket;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code ticketflow.ticket.issued} in the common envelope: message id (UUID), type, version, UTC
 * timestamp, aggregate id (bookingId, also the Kafka key) and a minimal payload. The qrPayload is not
 * broadcast: whoever needs it reads it from the API.
 */
public record TicketIssuedEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        Long bookingId,
        Payload payload) {

    public static final String TOPIC = "ticketflow.ticket.issued";
    public static final String TYPE = "TicketIssued";
    public static final int VERSION = 1;

    public record Payload(Long eventId, Long customerId, String ticketCode, Instant issuedAt) {
    }

    public static TicketIssuedEvent of(Ticket ticket) {
        return new TicketIssuedEvent(UUID.randomUUID(), TYPE, VERSION, Instant.now(), ticket.getBookingId(),
                new Payload(ticket.getEventId(), ticket.getCustomerId(), ticket.getCode(), ticket.getIssuedAt()));
    }
}
