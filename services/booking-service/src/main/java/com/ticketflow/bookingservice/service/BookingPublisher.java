package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.entities.BookingTransition;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.repos.BookingTransitionRepo;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "ticketflow.booking.publisher.enabled", havingValue = "true")
class BookingPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(BookingPublisher.class);
    private static final Map<BookingStatus, String> EVENT_TYPES = Map.of(
            BookingStatus.CONFIRMED, "BookingConfirmed",
            BookingStatus.CANCELLED, "BookingCancelled",
            BookingStatus.EXPIRED, "BookingExpired");

    private final BookingTransitionRepo transitions;
    private final BookingRepo bookings;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    BookingPublisher(BookingTransitionRepo transitions, BookingRepo bookings,
                     KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.transitions = transitions;
        this.bookings = bookings;
        this.kafka = kafka;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${ticketflow.booking.publisher.interval-ms:2000}")
    void publish() {
        for (BookingTransition transition :
                transitions.findPendingPublications(EVENT_TYPES.keySet(), PageRequest.of(0, 50))) {
            Booking booking = bookings.findById(transition.getBookingId()).orElseThrow();
            String key = booking.getId().toString();
            if (!transition.isSnapshotPublished()) {
                String snapshot = json.writeValueAsString(Map.of(
                        "bookingId", booking.getId(),
                        "status", transition.getToStatus(),
                        "updatedAt", transition.getAt().toString()));
                if (!send("ticketflow.booking.status", key, snapshot, transition)) {
                    return;
                }
                transition.markSnapshotPublished();
                transitions.save(transition);
            }
            if (transition.isPublished() || !EVENT_TYPES.containsKey(transition.getToStatus())) {
                continue;
            }
            String topic = "ticketflow.booking." + switch (transition.getToStatus()) {
                case CONFIRMED -> "confirmed";
                case CANCELLED -> "cancelled";
                case EXPIRED -> "expired";
                default -> throw new IllegalStateException("Unsupported transition event");
            };
            String event = json.writeValueAsString(Map.of(
                    "eventId", transition.getEventId(),
                    "eventType", EVENT_TYPES.get(transition.getToStatus()),
                    "eventVersion", 1,
                    "occurredAt", transition.getAt().toString(),
                    "bookingId", booking.getId(),
                    "payload", Map.of("bookingId", booking.getId(), "customerId", booking.getCustomerId(),
                            "eventId", booking.getEventId(), "quantity", booking.getQuantity(),
                            "totalAmount", booking.getTotalAmount())));
            if (!send(topic, key, event, transition)) {
                return;
            }
            transition.markPublished();
            transitions.save(transition);
        }
    }

    private boolean send(String topic, String key, String message, BookingTransition transition) {
        try {
            kafka.send(topic, key, message).get(5, TimeUnit.SECONDS);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | KafkaException exception) {
            LOG.warn("Booking event {} remains pending for {}", transition.getEventId(), topic, exception);
        }
        return false;
    }
}
