package com.ticketflow.checkinservice.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
import org.junit.jupiter.api.Test;
import org.springframework.kafka.event.ListenerContainerIdleEvent;

/**
 * The door is open only while the cancellations are known to be up to date: after the initial re-read,
 * then as long as "reached the end of the topic" keeps being confirmed.
 */
class RevocationCatchUpTest {

    private static final TopicPartition P0 = new TopicPartition(BookingCancelledEvent.TOPIC, 0);
    private static final TopicPartition P1 = new TopicPartition(BookingCancelledEvent.TOPIC, 1);
    private static final Duration MAX_STALENESS = Duration.ofSeconds(15);

    private final MockConsumer<String, String> consumer = new MockConsumer<>("earliest");
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-01T18:00:00Z"));
    private final RevocationCatchUp catchUp = new RevocationCatchUp(true, MAX_STALENESS, clock);

    private MockConsumer<String, String> assignedAt(long p0, long p1, long endP0, long endP1) {
        consumer.assign(List.of(P0, P1));
        consumer.updateEndOffsets(Map.of(P0, endP0, P1, endP1));
        consumer.seek(P0, p0);
        consumer.seek(P1, p1);
        return consumer;
    }

    private static ListenerContainerIdleEvent idle(Consumer<?, ?> consumer) {
        return new ListenerContainerIdleEvent(new Object(), new Object(), 1000, BookingCancelledListener.ID + "-0",
                List.of(P0, P1), consumer, false);
    }

    /** A consumer whose broker cannot be reached: end offsets time out. */
    @SuppressWarnings("unchecked")
    private static Consumer<String, String> brokerDown() {
        Consumer<String, String> down = mock(Consumer.class);
        when(down.assignment()).thenReturn(Set.of(P0));
        when(down.endOffsets(anyCollection(), any(Duration.class))).thenThrow(new KafkaException("broker unreachable"));
        return down;
    }

    @Test
    void theDoorStaysClosedWhileAPartitionIsStillBeingReRead() {
        catchUp.onIdle(idle(assignedAt(30, 4, 30, 9))); // partition 1: 5 cancellations still to read

        assertThat(catchUp.isReady()).isFalse();
    }

    @Test
    void theDoorOpensOnceEveryPartitionReachedItsEnd() {
        catchUp.onIdle(idle(assignedAt(30, 4, 30, 9)));

        consumer.seek(P1, 9);
        catchUp.onIdle(idle(consumer));

        assertThat(catchUp.isReady()).isTrue();
    }

    @Test
    void aRebalanceClosesTheDoorAgainUntilTheNewReReadIsComplete() {
        catchUp.onIdle(idle(assignedAt(30, 9, 30, 9)));
        assertThat(catchUp.isReady()).isTrue();

        catchUp.restart();

        assertThat(catchUp.isReady()).isFalse();
    }

    @Test
    void withoutAssignmentOrBrokerTheDoorStaysClosedAtStart() {
        assertThat(RevocationCatchUp.reachedEnd(consumer)).isFalse(); // nothing assigned yet

        catchUp.onIdle(idle(brokerDown()));

        assertThat(catchUp.isReady()).isFalse();
    }

    @Test
    void kafkaGoingDownAfterTheStartClosesTheDoorOnceFreshnessCanNoLongerBeConfirmed() {
        catchUp.onIdle(idle(assignedAt(30, 9, 30, 9)));
        assertThat(catchUp.isReady()).isTrue();

        // Broker down: every check fails; the door stays open only within max-staleness of the last success.
        Consumer<String, String> down = brokerDown();
        clock.advance(Duration.ofSeconds(10));
        catchUp.onIdle(idle(down));
        assertThat(catchUp.isReady()).isTrue();

        clock.advance(Duration.ofSeconds(6));
        catchUp.onIdle(idle(down));
        assertThat(catchUp.isReady()).isFalse();

        // Broker back and the consumer at the end of the topic: open again.
        catchUp.onIdle(idle(consumer));
        assertThat(catchUp.isReady()).isTrue();
    }

    @Test
    void aConsumerFallingBehindAlsoClosesTheDoor() {
        catchUp.onIdle(idle(assignedAt(30, 9, 30, 9)));

        consumer.updateEndOffsets(Map.of(P0, 30L, P1, 500L)); // a burst of cancellations not read yet
        clock.advance(Duration.ofSeconds(16));
        catchUp.onIdle(idle(consumer));

        assertThat(catchUp.isReady()).isFalse();
    }

    @Test
    void duringAFlowOfRecordsFreshnessIsReCheckedEveryThirdOfMaxStaleness() {
        assertThat(catchUp.dueForCheck()).isTrue(); // never confirmed
        catchUp.onIdle(idle(assignedAt(30, 9, 30, 9)));
        assertThat(catchUp.dueForCheck()).isFalse();

        clock.advance(Duration.ofSeconds(6));

        assertThat(catchUp.dueForCheck()).isTrue();
    }

    @Test
    void theWaitCanBeTurnedOffForAnEventDayWithTheBrokerDown() {
        assertThat(new RevocationCatchUp(false, MAX_STALENESS, clock).isReady()).isTrue();
    }
}
