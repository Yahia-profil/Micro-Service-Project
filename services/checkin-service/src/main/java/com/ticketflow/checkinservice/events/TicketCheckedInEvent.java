package com.ticketflow.checkinservice.events;

import com.ticketflow.checkinservice.entities.CheckIn;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code ticketflow.ticket.checked-in} in the common envelope: message id (UUID), type, version, UTC
 * timestamp, aggregate id (bookingId, also the Kafka key) and a minimal payload. No personal data:
 * checkin-service never knows the customer.
 */
public record TicketCheckedInEvent(
        UUID eventId,
        String eventType,
        int eventVersion,
        Instant occurredAt,
        Long bookingId,
        Payload payload) {

    public static final String TOPIC = "ticketflow.ticket.checked-in";
    public static final String TYPE = "TicketCheckedIn";
    public static final int VERSION = 1;

    public record Payload(Long eventId, String ticketCode, String gate, Instant checkedInAt) {
    }

    public static TicketCheckedInEvent of(CheckIn checkIn) {
        return new TicketCheckedInEvent(UUID.randomUUID(), TYPE, VERSION, Instant.now(), checkIn.getBookingId(),
                new Payload(checkIn.getEventId(), checkIn.getTicketCode(), checkIn.getGate(),
                        checkIn.getCheckedInAt()));
    }
}
