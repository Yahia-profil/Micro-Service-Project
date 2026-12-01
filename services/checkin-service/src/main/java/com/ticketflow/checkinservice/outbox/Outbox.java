package com.ticketflow.checkinservice.outbox;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records a message to publish. MANDATORY transaction: the message is committed together with the
 * change it announces (or not at all), never on its own.
 */
@Component
public class Outbox {

    private final OutboxRepo events;
    private final JsonMapper json;

    public Outbox(OutboxRepo events, JsonMapper json) {
        this.events = events;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEvent enqueue(String topic, String key, UUID eventId, String eventType, Object message) {
        return events.save(new OutboxEvent(eventId, topic, key, eventType, json.writeValueAsString(message),
                Instant.now()));
    }
}
