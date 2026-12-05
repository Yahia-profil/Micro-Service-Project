package com.ticketflow.notificationservice.event;

import com.ticketflow.notificationservice.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

@Component
public class NotificationEventListener {

    private static final String BOOKING_CONFIRMED = "ticketflow.booking.confirmed";
    private static final String BOOKING_EXPIRED = "ticketflow.booking.expired";
    private static final String PAYMENT_FAILED = "ticketflow.payment.failed";
    private static final String WAITLIST_OFFER = "ticketflow.waitlist.offer";

    private final JsonMapper jsonMapper;
    private final NotificationService notificationService;

    public NotificationEventListener(
            JsonMapper jsonMapper,
            NotificationService notificationService
    ) {
        this.jsonMapper = jsonMapper;
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = {
            BOOKING_CONFIRMED, BOOKING_EXPIRED, PAYMENT_FAILED, WAITLIST_OFFER
    })
    public void receive(ConsumerRecord<String, String> record) {
        JsonNode envelope = jsonMapper.readTree(record.value());
        if (envelope.path("eventVersion").asInt() != 1) {
            throw new IllegalArgumentException("Unsupported notification event version");
        }

        JsonNode payload = envelope.path("payload");
        long recipient = payload.path("customerId").asLong();
        if (recipient <= 0) {
            throw new IllegalArgumentException("A positive customerId is required");
        }

        UUID eventId = UUID.fromString(envelope.path("eventId").asText());

        switch (record.topic()) {
            case BOOKING_CONFIRMED -> notificationService.notify(
                    eventId, recipient, "Booking confirmed", "Your booking is confirmed."
            );
            case BOOKING_EXPIRED -> notificationService.notify(
                    eventId, recipient, "Booking expired", "Your booking hold has expired."
            );
            case PAYMENT_FAILED -> {
                if ("DECLINED".equals(payload.path("status").asText())) {
                    notificationService.notify(
                            eventId, recipient, "Payment declined", "Your payment was declined."
                    );
                }
            }
            case WAITLIST_OFFER -> notificationService.notify(
                    eventId, recipient, "Waitlist offer", "A place is available for you."
            );
            default -> throw new IllegalArgumentException("Unexpected notification topic");
        }
    }
}