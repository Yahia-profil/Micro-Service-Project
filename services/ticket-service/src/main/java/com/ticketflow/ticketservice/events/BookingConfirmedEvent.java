package com.ticketflow.ticketservice.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.UUID;

/**
 * Local copy of a {@code ticketflow.booking.confirmed} message, limited to what ticket-service uses.
 * Common envelope (contracts/events/envelope.schema.json): {@code eventId} is the MESSAGE id (UUID),
 * {@code bookingId} the aggregate id and Kafka key. The payload is PROPOSED until the integrator adds
 * contracts/events/ticketflow.booking.confirmed.json: {@code {"eventId": <event (concert) id>,
 * "customerId": ...}}. Unknown fields are ignored, so booking-service can add fields freely.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingConfirmedEvent(
        @NotNull UUID eventId,
        @NotBlank String eventType,
        @NotNull @Positive Integer eventVersion,
        Instant occurredAt,
        @NotNull @Positive Long bookingId,
        @NotNull @Valid Payload payload) {

    public static final String TOPIC = "ticketflow.booking.confirmed";
    public static final String TYPE = "BookingConfirmed";
    public static final int VERSION = 1;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Payload(
            @NotNull @Positive Long eventId,
            @NotNull @Positive Long customerId) {
    }

    /** Shortcut for tests and simulations: a version-1 message with a fresh message id. */
    public static BookingConfirmedEvent of(Long bookingId, Long eventId, Long customerId) {
        return new BookingConfirmedEvent(UUID.randomUUID(), TYPE, VERSION, Instant.now(), bookingId,
                new Payload(eventId, customerId));
    }
}
