package com.ticketflow.waitlistservice.event;

import com.ticketflow.waitlistservice.service.WaitlistService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class WaitlistEvents {
    private final WaitlistService service;
    private final JsonMapper json;

    WaitlistEvents(WaitlistService service, JsonMapper json) {
        this.service = service;
        this.json = json;
    }

    @KafkaListener(topics = "ticketflow.event.sold-out")
    void soldOut(String message) {
        var event = json.readTree(message);
        long id = event.path("payload").path("eventId").asLong();
        if (id > 0 && event.path("eventVersion").asInt() == 1
                && event.path("eventType").asString().equals("EventSoldOut")) {
            service.activate(id);
        }
    }

    @KafkaListener(topics = "ticketflow.seat.released")
    void seatsReleased(String message) {
        var event = json.readTree(message);
        var payload = event.path("payload");
        long id = payload.path("eventId").asLong();
        int quantity = payload.path("quantity").asInt(1);
        if (id <= 0 || quantity < 1 || event.path("eventVersion").asInt() != 1
                || !event.path("eventType").asString().equals("SeatReleased")) {
            return;
        }
        UUID messageId = UUID.fromString(event.path("eventId").asString());
        Instant now = Instant.now();
        for (int index = 0; index < quantity; index++) {
            UUID seat = index == 0 ? messageId
                    : UUID.nameUUIDFromBytes((messageId + ":" + index).getBytes(StandardCharsets.UTF_8));
            service.handleSeatReleased(seat, id, now);
        }
    }

    @KafkaListener(topics = "ticketflow.booking.confirmed")
    void bookingConfirmed(String message) {
        var event = json.readTree(message);
        var payload = event.path("payload");
        long id = payload.path("eventId").asLong();
        long customer = payload.path("customerId").asLong();
        if (id > 0 && customer > 0 && event.path("eventVersion").asInt() == 1
                && event.path("eventType").asString().equals("BookingConfirmed")) {
            service.bookingConfirmed(id, customer, Instant.parse(event.path("occurredAt").asString()));
        }
    }
}
