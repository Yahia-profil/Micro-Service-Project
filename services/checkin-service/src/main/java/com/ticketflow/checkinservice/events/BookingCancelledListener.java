package com.ticketflow.checkinservice.events;

import com.ticketflow.checkinservice.service.RevocationService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.AbstractConsumerSeekAware;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes {@code ticketflow.booking.cancelled} so the door refuses the tickets of cancelled bookings,
 * without any call to ticket-service. A message that can never succeed is logged and skipped; any other
 * failure is rethrown for the bounded retry of Spring Kafka.
 * <p>
 * Every instance must know EVERY cancellation (a ticket can be scanned at any gate), so each instance has
 * its own consumer group ({@code ticketflow.revocations.group-id}, suffixed with TICKETFLOW_INSTANCE_ID, stable
 * across restarts) and reads all partitions; a shared group would split the cancellations between instances.
 * The list is persistent (it also keeps cancellations older than the topic retention); every assignment
 * still seeks to the beginning, so a lost or reset database is rebuilt too (replays are idempotent).
 * {@link RevocationCatchUp} keeps the door closed until the end of the topic is reached.
 */
@Component
public class BookingCancelledListener extends AbstractConsumerSeekAware {

    static final String ID = "revocations";

    private static final Logger log = LoggerFactory.getLogger(BookingCancelledListener.class);

    private final RevocationService revocations;
    private final RevocationCatchUp catchUp;
    private final JsonMapper json;
    private final Validator validator;

    public BookingCancelledListener(RevocationService revocations, RevocationCatchUp catchUp, JsonMapper json,
                                    Validator validator) {
        this.revocations = revocations;
        this.catchUp = catchUp;
        this.json = json;
        this.validator = validator;
    }

    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> assignments, ConsumerSeekCallback callback) {
        super.onPartitionsAssigned(assignments, callback);
        catchUp.restart();
        callback.seekToBeginning(assignments.keySet());
    }

    // A poll must not advance the position beyond the cancellation we've persisted.
    @KafkaListener(id = ID, topics = BookingCancelledEvent.TOPIC, groupId = "${ticketflow.revocations.group-id}",
            properties = "max.poll.records=1")
    public void onMessage(String message, Consumer<?, ?> consumer) {
        handle(message);
        // During a steady flow no idle event fires: confirm freshness here too, at most every max-staleness/3.
        if (catchUp.dueForCheck()) {
            catchUp.check(consumer);
        }
    }

    /** Processes one message; empty when it was skipped, otherwise whether it was new. */
    public Optional<Boolean> handle(String message) {
        BookingCancelledEvent event;
        try {
            event = json.readValue(message, BookingCancelledEvent.class);
        } catch (JacksonException e) {
            log.warn("Skipped unreadable {} message: {}", BookingCancelledEvent.TOPIC, e.getOriginalMessage());
            return Optional.empty();
        }
        Set<ConstraintViolation<BookingCancelledEvent>> violations = validator.validate(event);
        if (!violations.isEmpty()) {
            ConstraintViolation<BookingCancelledEvent> first = violations.iterator().next();
            log.warn("Skipped invalid {} message (eventId={}): {} {}", BookingCancelledEvent.TOPIC,
                    event.eventId(), first.getPropertyPath(), first.getMessage());
            return Optional.empty();
        }
        if (!BookingCancelledEvent.TYPE.equals(event.eventType())
                || event.eventVersion() != BookingCancelledEvent.VERSION) {
            log.warn("Skipped {} message (eventId={}) with unsupported type/version {} v{}",
                    BookingCancelledEvent.TOPIC, event.eventId(), event.eventType(), event.eventVersion());
            return Optional.empty();
        }
        boolean recorded = revocations.record(event);
        if (recorded) {
            log.info("Booking {} cancelled: its ticket is refused at the entrance", event.bookingId());
        }
        return Optional.of(recorded);
    }
}
