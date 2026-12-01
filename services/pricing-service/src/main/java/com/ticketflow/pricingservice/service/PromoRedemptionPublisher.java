package com.ticketflow.pricingservice.service;

import com.ticketflow.pricingservice.model.PromoRedemption;
import com.ticketflow.pricingservice.repository.PromoRedemptionRepository;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class PromoRedemptionPublisher {
    private static final Logger LOG = LoggerFactory.getLogger(PromoRedemptionPublisher.class);
    private final PromoRedemptionRepository redemptions;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    public PromoRedemptionPublisher(PromoRedemptionRepository redemptions, KafkaTemplate<String, String> kafka,
                                   JsonMapper json) {
        this.redemptions = redemptions;
        this.kafka = kafka;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${pricing.events.publish-interval-ms:2000}",
            initialDelayString = "${pricing.events.initial-delay-ms:2000}")
    public void publishPending() {
        for (PromoRedemption redemption : redemptions.findTop50ByPublishedFalseOrderByIdAsc()) {
            String event = json.writeValueAsString(Map.of(
                    "eventId", redemption.getEventId(),
                    "eventType", "PromoRedeemed",
                    "eventVersion", 1,
                    "occurredAt", redemption.getRedeemedAt().toString(),
                    "bookingId", redemption.getBookingId(),
                    "payload", Map.of(
                            "promoCode", redemption.getPromoCode(), "quantity", redemption.getQuantity(),
                            "discount", redemption.getDiscountAmount(), "total", redemption.getFinalTotal())));
            try {
                kafka.send(PricingService.TOPIC_PROMO_REDEEMED, redemption.getPromoCode(), event)
                        .get(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | TimeoutException | KafkaException exception) {
                LOG.warn("Promo redemption event {} remains pending", redemption.getEventId(), exception);
                return;
            }
            redemption.markPublished();
            redemptions.save(redemption);
        }
    }
}
