package com.ticketflow.checkinservice.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.event.ListenerContainerIdleEvent;

/** The door opens only once the cancellations have been re-read up to the end of the topic. */
class RevocationCatchUpTest {

    private static final TopicPartition P0 = new TopicPartition(BookingCancelledEvent.TOPIC, 0);
    private static final TopicPartition P1 = new TopicPartition(BookingCancelledEvent.TOPIC, 1);

    private final MockConsumer<String, String> consumer = new MockConsumer<>("earliest");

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

    @Test
    void theDoorStaysClosedWhileAPartitionIsStillBeingReRead() {
        RevocationCatchUp catchUp = new RevocationCatchUp(true);

        catchUp.onIdle(idle(assignedAt(30, 4, 30, 9))); // partition 1: 5 cancellations still to read

        assertThat(catchUp.isReady()).isFalse();
    }

    @Test
    void theDoorOpensOnceEveryPartitionReachedItsEnd() {
        RevocationCatchUp catchUp = new RevocationCatchUp(true);
        catchUp.onIdle(idle(assignedAt(30, 4, 30, 9)));

        consumer.seek(P1, 9);
        catchUp.onIdle(idle(consumer));

        assertThat(catchUp.isReady()).isTrue();
    }

    @Test
    void aRebalanceClosesTheDoorAgainUntilTheNewReReadIsComplete() {
        RevocationCatchUp catchUp = new RevocationCatchUp(true);
        catchUp.onIdle(idle(assignedAt(30, 9, 30, 9)));
        assertThat(catchUp.isReady()).isTrue();

        catchUp.restart();

        assertThat(catchUp.isReady()).isFalse();
    }

    @Test
    void withoutAssignmentOrBrokerTheDoorStaysClosed() {
        assertThat(RevocationCatchUp.reachedEnd(consumer)).isFalse(); // nothing assigned yet

        @SuppressWarnings("unchecked")
        Consumer<String, String> brokerDown = mock(Consumer.class);
        when(brokerDown.assignment()).thenReturn(Set.of(P0));
        when(brokerDown.endOffsets(anyCollection(), any(Duration.class)))
                .thenThrow(new KafkaException("broker unreachable"));
        RevocationCatchUp catchUp = new RevocationCatchUp(true);

        catchUp.onIdle(idle(brokerDown));

        assertThat(catchUp.isReady()).isFalse();
    }

    @Test
    void theWaitCanBeTurnedOffForAnEventDayWithTheBrokerDown() {
        assertThat(new RevocationCatchUp(false).isReady()).isTrue();
    }
}
