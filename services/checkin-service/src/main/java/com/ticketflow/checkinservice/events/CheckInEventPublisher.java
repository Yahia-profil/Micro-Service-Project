package com.ticketflow.checkinservice.events;

/**
 * Output port for {@code ticketflow.ticket.checked-in}. Kafka by default
 * ({@code KafkaCheckInEventPublisher}); {@code ticketflow.events.publisher=log} only logs (tests, or
 * running without a broker).
 */
public interface CheckInEventPublisher {

    void ticketCheckedIn(TicketCheckedInEvent event);
}
