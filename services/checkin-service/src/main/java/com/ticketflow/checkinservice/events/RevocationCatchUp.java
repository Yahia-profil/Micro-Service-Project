package com.ticketflow.checkinservice.events;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
 * Tells whether the revocation list is known to be up to date. The door is open only while it is:
 * <ul>
 *   <li>after a (re)start or a new partition assignment, {@code ticketflow.booking.cancelled} is re-read from
 *       the beginning; until the consumer has reached the end of every partition, a cancelled ticket could
 *       still get in, so scans get 503;</li>
 *   <li>afterwards, "up to date" is confirmed again on every idle event of the listener container (every
 *       {@code spring.kafka.listener.idle-event-interval} without a record) and, during a steady flow of
 *       cancellations, after the records themselves. If no confirmation succeeded for
 *       {@code ticketflow.revocations.max-staleness} (Kafka down: end offsets cannot be read, or the
 *       consumer fell behind), the door closes again (503) and reopens on the next successful confirmation.</li>
 * </ul>
 * {@code ticketflow.revocations.require-catch-up=false} opens the door without any check (event day with the
 * broker down: entries are then admitted without knowing the latest cancellations).
 */
@Component
public class RevocationCatchUp {

    private static final Logger log = LoggerFactory.getLogger(RevocationCatchUp.class);
    private static final Duration BROKER_TIMEOUT = Duration.ofSeconds(5);

    private final boolean required;
    private final Duration maxStaleness;
    private final Clock clock;
    /** Last time the consumer was seen at the end of every partition; null = not since the last (re)assignment. */
    private volatile Instant confirmedAt;
    private final AtomicBoolean open = new AtomicBoolean(false);

    public RevocationCatchUp(@Value("${ticketflow.revocations.require-catch-up:true}") boolean required,
                             @Value("${ticketflow.revocations.max-staleness:15s}") Duration maxStaleness,
                             Clock clock) {
        this.required = required;
        this.maxStaleness = maxStaleness;
        this.clock = clock;
    }

    public boolean isReady() {
        if (!required) {
            return true;
        }
        Instant at = confirmedAt;
        boolean fresh = at != null && !clock.instant().isAfter(at.plus(maxStaleness));
        if (!fresh && open.compareAndSet(true, false)) {
            log.warn("Revocations not confirmed up to date since {} (Kafka unreachable or consumer behind): "
                    + "the entrance is closed until they are", at);
        }
        return fresh;
    }

    /** New assignment: the list is being re-read from the beginning. */
    void restart() {
        confirmedAt = null;
    }

    @EventListener(condition = "event.listenerId.startsWith('" + BookingCancelledListener.ID + "')")
    public void onIdle(ListenerContainerIdleEvent event) {
        check(event.getConsumer());
    }

    /** True when the last confirmation is old enough to be worth a new one while records are flowing. */
    boolean dueForCheck() {
        Instant at = confirmedAt;
        return at == null || clock.instant().isAfter(at.plus(maxStaleness.dividedBy(3)));
    }

    /** Runs on the consumer thread (idle events and records are delivered there), so using the consumer is safe. */
    void check(Consumer<?, ?> consumer) {
        if (reachedEnd(consumer)) {
            confirmedAt = clock.instant();
            if (open.compareAndSet(false, true)) {
                log.info("Revocation list up to date with {}: the entrance is open", BookingCancelledEvent.TOPIC);
            }
        }
    }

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
