package com.ticketflow.ticketservice.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.UUID;

/**
 * Local copy of a {@code ticketflow.booking.cancelled} message, limited to the envelope: ticket-service
 * only needs {@code bookingId} (aggregate id and Kafka key). The payload is ignored, so any payload
 * booking-service chooses is accepted (no contracts/events/ticketflow.booking.cancelled.json yet).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingCancelledEvent(
        @NotNull UUID eventId,
        @NotBlank String eventType,
        @NotNull @Positive Integer eventVersion,
        Instant occurredAt,
        @NotNull @Positive Long bookingId) {

    public static final String TOPIC = "ticketflow.booking.cancelled";
    public static final String TYPE = "BookingCancelled";
    public static final int VERSION = 1;

    /** Shortcut for tests and simulations: a version-1 message with a fresh message id. */
    public static BookingCancelledEvent of(Long bookingId) {
        return new BookingCancelledEvent(UUID.randomUUID(), TYPE, VERSION, Instant.now(), bookingId);
    }
}
