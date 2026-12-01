package com.ticketflow.ticketservice.events;

import com.ticketflow.ticketservice.service.TicketRevoker;
import com.ticketflow.ticketservice.service.TicketRevoker.CancelResult;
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
 * Consumes {@code ticketflow.booking.cancelled} (group = spring.application.name): records the
 * cancellation and revokes the ticket if it was already issued. Same error policy as
 * {@link BookingConfirmedListener}: a message that can never succeed is logged and skipped, any other
 * failure is rethrown for the bounded retry of Spring Kafka. Replays are harmless.
 */
@Component
public class BookingCancelledListener {

    private static final Logger log = LoggerFactory.getLogger(BookingCancelledListener.class);

    private final TicketRevoker revoker;
    private final JsonMapper json;
    private final Validator validator;

    public BookingCancelledListener(TicketRevoker revoker, JsonMapper json, Validator validator) {
        this.revoker = revoker;
        this.json = json;
        this.validator = validator;
    }

    @KafkaListener(topics = BookingCancelledEvent.TOPIC, groupId = "${spring.application.name}")
    public void onMessage(String message) {
        handle(message);
    }

    /** Processes one message; empty when it was skipped. */
    public Optional<CancelResult> handle(String message) {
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
        CancelResult result = revoker.cancel(event);
        result.revokedTicket().ifPresentOrElse(
                ticket -> log.info("Booking {} cancelled: ticket {} revoked", event.bookingId(), ticket.getCode()),
                () -> log.info("Booking {} cancelled before any ticket: none will be issued", event.bookingId()));
        return Optional.of(result);
    }
}
