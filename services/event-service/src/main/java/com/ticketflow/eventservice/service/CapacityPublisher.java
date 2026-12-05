package com.ticketflow.eventservice.service;

import com.ticketflow.eventservice.repos.CapacityOutbox;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "ticketflow.capacity.publisher.enabled", havingValue = "true")
class CapacityPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(CapacityPublisher.class);
    private final CapacityOutbox outbox;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    CapacityPublisher(CapacityOutbox outbox, KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.json = json;
    }

    @Scheduled(fixedDelay = 1000)
    void publish() {
        for (var change : outbox.findTop50ByOrderByIdAsc()) {
            String topic = change.isSoldOut() ? "ticketflow.event.sold-out" : "ticketflow.seat.released";
            String value = json.writeValueAsString(Map.of(
                    "eventId", change.getMessageId(), "eventVersion", 1,
                    "eventType", change.isSoldOut() ? "EventSoldOut" : "SeatReleased",
                    "occurredAt", change.getOccurredAt().toString(),
                    "payload", Map.of("eventId", change.getEventId(), "quantity", change.getQuantity())));
            try {
                kafka.send(topic, change.getEventId().toString(), value).get(5, TimeUnit.SECONDS);
                outbox.deleteById(change.getId());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | TimeoutException | KafkaException ex) {
                LOG.warn("Capacity event {} remains pending", change.getMessageId(), ex);
                return;
            }
        }
    }
}
