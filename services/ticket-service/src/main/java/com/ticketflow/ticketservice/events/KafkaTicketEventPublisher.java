package com.ticketflow.ticketservice.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes {@code ticketflow.ticket.issued} as a JSON string, key = bookingId (same partition, so same
 * order, for every message of a booking). Called after the commit: a failure is logged and does not
 * undo the ticket (no outbox yet, see docs/equipe/02-kafka-et-topics.md section 5).
 */
@Component
@ConditionalOnProperty(name = "ticketflow.events.publisher", havingValue = "kafka", matchIfMissing = true)
class KafkaTicketEventPublisher implements TicketEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaTicketEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    KafkaTicketEventPublisher(KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    @Override
    public void ticketIssued(TicketIssuedEvent event) {
        try {
            kafka.send(TicketIssuedEvent.TOPIC, event.bookingId().toString(), json.writeValueAsString(event))
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            log.error("{} not published for bookingId={} (eventId={})", TicketIssuedEvent.TOPIC,
                                    event.bookingId(), event.eventId(), error);
                        }
                    });
        } catch (RuntimeException e) {
            log.error("{} not published for bookingId={} (eventId={})", TicketIssuedEvent.TOPIC,
                    event.bookingId(), event.eventId(), e);
        }
    }
}
