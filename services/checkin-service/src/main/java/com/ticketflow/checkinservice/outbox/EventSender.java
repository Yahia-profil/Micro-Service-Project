package com.ticketflow.checkinservice.outbox;

/**
 * Sends one outbox message and returns only once it is acknowledged; throws otherwise, and the relay
 * retries later with the same message. Kafka by default ({@code KafkaEventSender});
 * {@code ticketflow.events.publisher=log} only logs (tests, or running without a broker).
 */
public interface EventSender {

    void send(OutboxEvent event);
}
