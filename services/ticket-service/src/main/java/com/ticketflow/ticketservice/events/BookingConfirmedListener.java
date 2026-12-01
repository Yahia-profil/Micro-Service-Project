package com.ticketflow.ticketservice.events;

import com.ticketflow.ticketservice.exceptions.BookingCancelledException;
import com.ticketflow.ticketservice.exceptions.TicketConflictException;
import com.ticketflow.ticketservice.service.TicketIssuer;
import com.ticketflow.ticketservice.service.TicketIssuer.IssueResult;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes {@code ticketflow.booking.confirmed} (group = spring.application.name) and issues the ticket.
 * <p>
 * A message that can never succeed (unreadable JSON, missing field, unknown type or version, same
 * bookingId with another event/customer, booking already cancelled) is logged and skipped: retrying it would only block the
 * partition. Any other failure (database down...) is rethrown, so Spring Kafka's default error handler
 * retries it a bounded number of times. Replays are harmless: one ticket per bookingId.
 */
@Component
public class BookingConfirmedListener {

    private static final Logger log = LoggerFactory.getLogger(BookingConfirmedListener.class);

    private final TicketIssuer issuer;
    private final JsonMapper json;
    private final Validator validator;

    public BookingConfirmedListener(TicketIssuer issuer, JsonMapper json, Validator validator) {
        this.issuer = issuer;
        this.json = json;
        this.validator = validator;
    }

    @KafkaListener(topics = BookingConfirmedEvent.TOPIC, groupId = "${spring.application.name}")
    public void onMessage(String message) {
        handle(message);
    }

    /** Processes one message; empty when it was skipped. */
    public Optional<IssueResult> handle(String message) {
        BookingConfirmedEvent event;
        try {
            event = json.readValue(message, BookingConfirmedEvent.class);
        } catch (JacksonException e) {
            log.warn("Skipped unreadable {} message: {}", BookingConfirmedEvent.TOPIC, e.getOriginalMessage());
            return Optional.empty();
        }
        Set<ConstraintViolation<BookingConfirmedEvent>> violations = validator.validate(event);
        if (!violations.isEmpty()) {
            log.warn("Skipped invalid {} message (eventId={}): {}", BookingConfirmedEvent.TOPIC,
                    event.eventId(), violations.iterator().next().getPropertyPath() + " "
                            + violations.iterator().next().getMessage());
            return Optional.empty();
        }
        if (!BookingConfirmedEvent.TYPE.equals(event.eventType())
                || event.eventVersion() != BookingConfirmedEvent.VERSION) {
            log.warn("Skipped {} message (eventId={}) with unsupported type/version {} v{}",
                    BookingConfirmedEvent.TOPIC, event.eventId(), event.eventType(), event.eventVersion());
            return Optional.empty();
        }
        try {
            IssueResult result = issuer.issue(event);
            if (!result.created()) {
                log.info("Replay of bookingId={} (eventId={}): ticket {} already issued", event.bookingId(),
                        event.eventId(), result.ticket().getCode());
            }
            return Optional.of(result);
        } catch (TicketConflictException | BookingCancelledException e) {
            log.warn("Skipped {} message (eventId={}): {}", BookingConfirmedEvent.TOPIC, event.eventId(),
                    e.getMessage());
            return Optional.empty();
        }
    }
}
