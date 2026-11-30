package com.ticketflow.checkinservice.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes {@code ticketflow.ticket.checked-in} as a JSON string, key = bookingId (same partition, so same
 * order, for every message of a booking). Called after the commit: a failure is logged and does not
 * undo the entry (no outbox yet, see docs/equipe/02-kafka-et-topics.md section 5).
 */
@Component
@ConditionalOnProperty(name = "ticketflow.events.publisher", havingValue = "kafka", matchIfMissing = true)
class KafkaCheckInEventPublisher implements CheckInEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaCheckInEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    KafkaCheckInEventPublisher(KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    @Override
    public void ticketCheckedIn(TicketCheckedInEvent event) {
        try {
            kafka.send(TicketCheckedInEvent.TOPIC, event.bookingId().toString(), json.writeValueAsString(event))
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            log.error("{} not published for bookingId={} (eventId={})", TicketCheckedInEvent.TOPIC,
                                    event.bookingId(), event.eventId(), error);
                        }
                    });
        } catch (RuntimeException e) {
            log.error("{} not published for bookingId={} (eventId={})", TicketCheckedInEvent.TOPIC,
                    event.bookingId(), event.eventId(), e);
        }
    }
}
