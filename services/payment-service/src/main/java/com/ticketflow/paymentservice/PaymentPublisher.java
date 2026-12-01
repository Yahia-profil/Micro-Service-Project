package com.ticketflow.paymentservice;

import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "ticketflow.payment.publisher.enabled", matchIfMissing = true)
class PaymentPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(PaymentPublisher.class);

    private final PaymentRepository payments;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    PaymentPublisher(PaymentRepository payments, KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.payments = payments;
        this.kafka = kafka;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${ticketflow.payment.publisher.interval-ms:2000}")
    void publish() {
        // The payment row doubles as the outbox. Replays preserve the event ID.
        for (Payment payment : payments.findTop50ByPublishedFalseOrderByIdAsc()) {
            boolean approved = payment.status == Payment.Outcome.APPROVED;
            String topic = approved ? "ticketflow.payment.succeeded" : "ticketflow.payment.failed";
            String event = json.writeValueAsString(Map.of(
                    "eventId", payment.eventId,
                    "eventType", approved ? "PaymentSucceeded" : "PaymentFailed",
                    "eventVersion", 1,
                    "occurredAt", payment.createdAt.toString(),
                    "bookingId", payment.bookingId,
                    "payload", Map.of("paymentId", payment.id, "customerId", payment.customerId,
                            "amount", payment.amount, "status", payment.status)));
            try {
                kafka.send(topic, payment.bookingId.toString(), event).get(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | TimeoutException | org.apache.kafka.common.KafkaException exception) {
                LOG.warn("Payment event {} remains pending for {}", payment.eventId, topic, exception);
                return;
            }
            payment.published = true;
            payments.save(payment);
        }
    }
}
