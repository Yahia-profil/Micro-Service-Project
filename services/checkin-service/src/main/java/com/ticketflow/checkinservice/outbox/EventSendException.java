package com.ticketflow.checkinservice.outbox;

/** The broker did not acknowledge the message: it stays in the outbox and is retried. */
public class EventSendException extends RuntimeException {
    public EventSendException(OutboxEvent event, Throwable cause) {
        super(event.getTopic() + " not acknowledged (eventId=" + event.getEventId() + ")", cause);
    }
}
