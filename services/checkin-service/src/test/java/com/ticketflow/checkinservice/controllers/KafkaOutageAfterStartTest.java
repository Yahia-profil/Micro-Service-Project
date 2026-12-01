package com.ticketflow.checkinservice.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.checkinservice.events.BookingCancelledEvent;
import com.ticketflow.checkinservice.events.RevocationCatchUp;
import com.ticketflow.checkinservice.repos.CheckInRepo;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import com.ticketflow.checkinservice.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.kafka.event.ListenerContainerIdleEvent;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Kafka goes down AFTER the start and a first successful scan: once the freshness of the cancellations can
 * no longer be confirmed (max-staleness), scans get 503; when Kafka is back and the consumer is at the end
 * of the topic again, the door reopens. The listener container does not run here: its idle events are
 * delivered by hand, with a MockConsumer (broker up) or a consumer whose calls fail (broker down).
 */
@SpringBootTest(properties = {"ticketflow.revocations.require-catch-up=true",
        "ticketflow.revocations.max-staleness=15s"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class KafkaOutageAfterStartTest {

    private static final TopicPartition P0 = new TopicPartition(BookingCancelledEvent.TOPIC, 0);

    @TestConfiguration
    static class ClockControl {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.parse("2026-12-01T18:00:00Z"));
        }
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    TicketSigner signer;

    @Autowired
    CheckInRepo checkIns;

    @Autowired
    RevocationCatchUp catchUp;

    @Autowired
    MutableClock clock;

    private final MockConsumer<String, String> brokerUp = new MockConsumer<>("earliest");

    @BeforeEach
    void clean() {
        checkIns.deleteAll();
        brokerUp.assign(List.of(P0));
        brokerUp.updateEndOffsets(Map.of(P0, 3L));
        brokerUp.seek(P0, 3L); // the 3 cancellations of the topic have been read
    }

    @SuppressWarnings("unchecked")
    private static Consumer<String, String> brokerDown() {
        Consumer<String, String> down = mock(Consumer.class);
        when(down.assignment()).thenReturn(Set.of(P0));
        when(down.endOffsets(anyCollection(), any(Duration.class))).thenThrow(new KafkaException("timeout"));
        return down;
    }

    private void idle(Consumer<?, ?> consumer) {
        catchUp.onIdle(new ListenerContainerIdleEvent(new Object(), new Object(), 1000, "revocations-0",
                List.of(P0), consumer, false));
    }

    private ResultActions scan(long bookingId, String code) throws Exception {
        String qr = signer.sign(new TicketPayload(bookingId, 7L, code, Instant.parse("2026-11-15T12:00:00Z")));
        return mockMvc.perform(post("/api/checkins").contentType(MediaType.APPLICATION_JSON)
                .content("{\"qrPayload\":\"" + qr + "\"}"));
    }

    @Test
    void scansAreBlockedWhileRevocationsCannotBeConfirmedFreshThenResumeAfterCatchUp() throws Exception {
        idle(brokerUp);
        scan(701, "TKT-OUTA-GE00-0001").andExpect(status().isCreated());

        // Kafka goes down: within max-staleness of the last confirmation, entries still work...
        Consumer<String, String> down = brokerDown();
        clock.advance(Duration.ofSeconds(10));
        idle(down);
        scan(702, "TKT-OUTA-GE00-0002").andExpect(status().isCreated());

        // ...past it, nobody gets in: a cancellation published meanwhile would be missed.
        clock.advance(Duration.ofSeconds(6));
        idle(down);
        scan(703, "TKT-OUTA-GE00-0003")
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.reason").value("REVOCATIONS_NOT_READY"));

        // Kafka is back and the consumer has caught up: the door reopens.
        idle(brokerUp);
        scan(703, "TKT-OUTA-GE00-0003").andExpect(status().isCreated());
    }
}
