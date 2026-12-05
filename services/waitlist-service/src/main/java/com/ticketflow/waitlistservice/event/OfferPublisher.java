package com.ticketflow.waitlistservice.event;

import com.ticketflow.waitlistservice.repository.WaitlistOfferMessageRepository;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

@Component
class OfferPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(OfferPublisher.class);
    private final WaitlistOfferMessageRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    OfferPublisher(WaitlistOfferMessageRepository outbox, KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${waitlist.offer.publish-ms:1000}")
    void publish() {
        for (var offer : outbox.findTop50ByOrderByOccurredAtAscIdAsc()) {
            String message = json.writeValueAsString(Map.of(
                    "eventId", offer.getId(), "eventType", "WaitlistOffer", "eventVersion", 1,
                    "occurredAt", offer.getOccurredAt().toString(),
                    "payload", Map.of("entryId", offer.getEntryId(), "eventId", offer.getEventId(),
                            "customerId", offer.getCustomerId(), "expiresAt", offer.getExpiresAt().toString())));
            try {
                kafka.send("ticketflow.waitlist.offer", offer.getEventId().toString(), message).get(5, TimeUnit.SECONDS);
                outbox.deleteById(offer.getId());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | TimeoutException | KafkaException ex) {
                LOG.warn("Waitlist offer {} remains pending", offer.getId(), ex);
                return;
            }
        }
    }
}
