package com.ticketflow.checkinservice.events;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.event.ListenerContainerIdleEvent;
import org.springframework.stereotype.Component;

/**
 * Tells whether the revocation list is complete. After a (re)start the list is rebuilt by re-reading
 * {@code ticketflow.booking.cancelled} from the beginning; until the consumer has reached the end of
 * every partition a cancelled ticket could still get in, so the door stays closed (503).
 * <p>
 * Checked on the listener container's idle events (no record for {@code spring.kafka.listener.idle-event-interval}):
 * ready once the position of every assigned partition has reached its end offset. If the broker cannot
 * be reached, end offsets cannot be read and the list stays "not ready" (fail closed).
 * {@code ticketflow.revocations.require-catch-up=false} opens the door without waiting (event day with
 * the broker down: entries are then admitted without knowing the cancellations).
 */
@Component
public class RevocationCatchUp {

    private static final Logger log = LoggerFactory.getLogger(RevocationCatchUp.class);
    private static final Duration BROKER_TIMEOUT = Duration.ofSeconds(5);

    private final boolean required;
    private final AtomicBoolean caughtUp = new AtomicBoolean(false);

    public RevocationCatchUp(@Value("${ticketflow.revocations.require-catch-up:true}") boolean required) {
        this.required = required;
    }

    public boolean isReady() {
        return !required || caughtUp.get();
    }

    /** New assignment: the list is being re-read from the beginning. */
    void restart() {
        caughtUp.set(false);
    }

    @EventListener(condition = "event.listenerId.startsWith('" + BookingCancelledListener.ID + "')")
    public void onIdle(ListenerContainerIdleEvent event) {
        if (!caughtUp.get() && reachedEnd(event.getConsumer())) {
            caughtUp.set(true);
            log.info("Revocation list caught up with {}: the entrance is open", BookingCancelledEvent.TOPIC);
        }
    }

    /** Runs on the consumer thread (idle events are published there), so using the consumer is safe. */
    static boolean reachedEnd(Consumer<?, ?> consumer) {
        Set<TopicPartition> assigned = consumer.assignment();
        if (assigned.isEmpty()) {
            return false;
        }
        try {
            Map<TopicPartition, Long> end = consumer.endOffsets(assigned, BROKER_TIMEOUT);
            for (TopicPartition partition : assigned) {
                if (consumer.position(partition, BROKER_TIMEOUT) < end.get(partition)) {
                    return false;
                }
            }
            return true;
        } catch (KafkaException brokerUnreachable) {
            return false;
        }
    }
}
