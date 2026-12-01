package com.ticketflow.ticketservice.outbox;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Sends the stored JSON (key = bookingId) and WAITS for the broker's acknowledgement: the outbox row is
 * marked published only after it. Producer settings (acks, timeouts) are in application.properties.
 */
@Component
@ConditionalOnProperty(name = "ticketflow.events.publisher", havingValue = "kafka", matchIfMissing = true)
class KafkaEventSender implements EventSender {

    private final KafkaTemplate<String, String> kafka;
    private final long ackTimeoutMs;

    KafkaEventSender(KafkaTemplate<String, String> kafka,
                     @Value("${ticketflow.outbox.ack-timeout-ms:15000}") long ackTimeoutMs) {
        this.kafka = kafka;
        this.ackTimeoutMs = ackTimeoutMs;
    }

    @Override
    public void send(OutboxEvent event) {
        try {
            kafka.send(event.getTopic(), event.getMessageKey(), event.getPayload())
                    .get(ackTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EventSendException(event, e);
        } catch (ExecutionException e) {
            throw new EventSendException(event, e.getCause());
        } catch (TimeoutException e) {
            throw new EventSendException(event, e);
        }
    }
}
