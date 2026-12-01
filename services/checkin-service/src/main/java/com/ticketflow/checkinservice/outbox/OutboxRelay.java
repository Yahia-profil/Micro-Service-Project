package com.ticketflow.checkinservice.outbox;

import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Publishes the outbox, oldest first, until the broker acknowledges each message. On a failure the
 * message stays pending (attempts and lastError recorded) and the round stops there, so a later message
 * of the same booking never overtakes it; the next round retries the SAME stored JSON, hence the same
 * {@code eventId}. Delivery is at least once: a crash between the acknowledgement and the update sends
 * the message again, and consumers deduplicate on {@code eventId}.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepo events;
    private final EventSender sender;

    public OutboxRelay(OutboxRepo events, EventSender sender) {
        this.events = events;
        this.sender = sender;
    }

    /** One round; returns how many messages were acknowledged. Scheduled unless relay.enabled=false. */
    @Scheduled(fixedDelayString = "${ticketflow.outbox.poll-interval-ms:1000}")
    public synchronized int publishPending() {
        List<OutboxEvent> pending = events.findTop50ByPublishedAtIsNullOrderByIdAsc();
        int published = 0;
        for (OutboxEvent event : pending) {
            try {
                sender.send(event);
            } catch (RuntimeException e) {
                event.markFailed(rootMessage(e));
                events.save(event);
                log.warn("{} {} (eventId={}) not published, attempt {}; retried later: {}", event.getTopic(),
                        event.getEventType(), event.getEventId(), event.getAttempts(), event.getLastError());
                return published;
            }
            event.markPublished(Instant.now());
            events.save(event);
            published++;
        }
        return published;
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
