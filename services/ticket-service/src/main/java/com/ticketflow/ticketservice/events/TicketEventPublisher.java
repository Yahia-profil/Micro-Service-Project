package com.ticketflow.ticketservice.events;

/**
 * Output port for {@code ticketflow.ticket.issued}. Kafka by default ({@code KafkaTicketEventPublisher});
 * {@code ticketflow.events.publisher=log} only logs (tests, or running without a broker).
 */
public interface TicketEventPublisher {

    void ticketIssued(TicketIssuedEvent event);
}
