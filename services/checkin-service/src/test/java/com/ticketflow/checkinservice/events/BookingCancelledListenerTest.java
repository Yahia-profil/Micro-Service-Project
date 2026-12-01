package com.ticketflow.checkinservice.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.ticketflow.checkinservice.repos.RevokedBookingRepo;
import com.ticketflow.checkinservice.service.RevocationService;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.listener.ConsumerSeekAware.ConsumerSeekCallback;
import tools.jackson.databind.json.JsonMapper;

/** The ticketflow.booking.cancelled consumer, called directly (no broker needed). */
@SpringBootTest
class BookingCancelledListenerTest {

    /** Consumer contract: a full message with fields checkin-service does not use is accepted. */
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
    BookingCancelledListener listener;

    @Autowired
    RevokedBookingRepo revoked;

    @Autowired
    RevocationService revocations;

    @Autowired
    JsonMapper json;

    @Autowired
    Validator validator;

    @BeforeEach
    void clean() {
        revoked.deleteAll();
    }

    @Test
    void theFullBookingCancelledMessageRevokesTheBookingOnce() {
        assertThat(listener.handle(BOOKING_CANCELLED)).contains(true);
        assertThat(listener.handle(BOOKING_CANCELLED)).contains(false); // redelivery: harmless

        assertThat(revoked.findByBookingId(502L)).hasValueSatisfying(r -> {
            assertThat(r.getMessageId()).hasToString("8a2d3f0b-4c6e-4d9f-a011-2b3c4d5e6f70");
            assertThat(r.getCancelledAt()).hasToString("2026-11-16T09:00:00Z");
        });
        assertThat(revoked.count()).isEqualTo(1);
    }

    @Test
    void messagesThatCanNeverSucceedAreSkippedWithoutThrowing() {
        assertThat(listener.handle("not json")).isEmpty();
        assertThat(listener.handle("{\"eventType\":\"BookingCancelled\"}")).isEmpty();
        assertThat(listener.handle(BOOKING_CANCELLED.replace("\"eventVersion\": 1", "\"eventVersion\": 2"))).isEmpty();
        assertThat(listener.handle(BOOKING_CANCELLED.replace("BookingCancelled", "BookingConfirmed"))).isEmpty();
        assertThat(listener.handle(BOOKING_CANCELLED.replace("\"bookingId\": 502,", ""))).isEmpty();

        assertThat(revoked.count()).isZero();
    }

    @Test
    void everyAssignmentRereadsTheTopicFromTheBeginningAndClosesTheDoorUntilCaughtUp() {
        RevocationCatchUp catchUp = new RevocationCatchUp(true, Duration.ofSeconds(15), Clock.systemUTC());
        BookingCancelledListener rebuilding = new BookingCancelledListener(revocations, catchUp, json, validator);
        ConsumerSeekCallback callback = mock(ConsumerSeekCallback.class);
        Map<TopicPartition, Long> assigned = Map.of(new TopicPartition(BookingCancelledEvent.TOPIC, 0), 12L);

        rebuilding.onPartitionsAssigned(assigned, callback);

        verify(callback).seekToBeginning(assigned.keySet());
        assertThat(catchUp.isReady()).isFalse();
    }
}
