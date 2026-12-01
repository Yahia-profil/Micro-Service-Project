package com.ticketflow.pricingservice.service;

import com.ticketflow.pricingservice.dto.PromoCodeRequest;
import com.ticketflow.pricingservice.dto.PromoCodeResponse;
import com.ticketflow.pricingservice.dto.QuoteRequest;
import com.ticketflow.pricingservice.dto.QuoteResponse;
import com.ticketflow.pricingservice.dto.RedeemPromoRequest;
import com.ticketflow.pricingservice.dto.RedeemPromoResponse;
import com.ticketflow.pricingservice.model.PromoCode;
import com.ticketflow.pricingservice.model.PromoRedemption;
import com.ticketflow.pricingservice.repository.PromoCodeRepository;
import com.ticketflow.pricingservice.repository.PromoRedemptionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PricingService {

    public static final String TOPIC_PROMO_REDEEMED = "ticketflow.promo.redeemed";
    public static final int EVENT_VERSION = 1;
    public static final String EVENT_TYPE_PROMO_REDEEMED = "PROMO_REDEEMED";

    private static final Logger log = LoggerFactory.getLogger(PricingService.class);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PromoCodeRepository promoCodeRepository;
    private final PromoRedemptionRepository promoRedemptionRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Clock clock;

    public PricingService(
            PromoCodeRepository promoCodeRepository,
            PromoRedemptionRepository promoRedemptionRepository,
            ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
            Clock clock
    ) {
        this.promoCodeRepository = promoCodeRepository;
        this.promoRedemptionRepository = promoRedemptionRepository;
        this.kafkaTemplate = kafkaTemplateProvider.getIfAvailable();
        this.clock = clock;
    }

    @Transactional
    public PromoCodeResponse createPromo(PromoCodeRequest request) {
        if (!request.validTo().isAfter(request.validFrom())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "validTo must be after validFrom");
        }
        String normalizedCode = normalizeCode(request.code());
        if (promoCodeRepository.findByCode(normalizedCode).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Promo code already exists");
        }
        try {
            PromoCode saved = promoCodeRepository.save(new PromoCode(
                    normalizedCode,
                    request.percentage().setScale(2, RoundingMode.HALF_UP),
                    request.validFrom(),
                    request.validTo(),
                    request.maxUses(),
                    0
            ));
            return toResponse(saved);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Promo code already exists");
        }
    }

    @Transactional(readOnly = true)
    public List<PromoCodeResponse> listPromos() {
        return promoCodeRepository.findAll().stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Calcule un devis sans jamais consommer une utilisation ni publier d'événement Kafka.
     */
    @Transactional(readOnly = true)
    public QuoteResponse calculateQuote(QuoteRequest request) {
        BigDecimal unitPrice = request.unitPrice().setScale(2, RoundingMode.HALF_UP);
        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(request.quantity())).setScale(2, RoundingMode.HALF_UP);
        BigDecimal zeroDiscount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        if (request.promoCode() == null || request.promoCode().isBlank()) {
            return new QuoteResponse(unitPrice, zeroDiscount, subtotal, false);
        }

        String normalizedCode = normalizeCode(request.promoCode());
        Optional<PromoCode> promoOpt = promoCodeRepository.findByCode(normalizedCode);
        if (promoOpt.isEmpty()) {
            return new QuoteResponse(unitPrice, zeroDiscount, subtotal, false);
        }

        PromoCode promo = promoOpt.get();
        Instant now = Instant.now(clock);
        boolean withinDates = !now.isBefore(promo.getValidFrom()) && !now.isAfter(promo.getValidTo());
        boolean withinUsage = promo.getUsedCount() < promo.getMaxUses();

        if (!withinDates || !withinUsage) {
            return new QuoteResponse(unitPrice, zeroDiscount, subtotal, false);
        }

        BigDecimal discount = computeDiscount(subtotal, promo.getPercentage());
        BigDecimal total = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);
        return new QuoteResponse(unitPrice, discount, total, true);
    }

    /**
     * Consomme un code promo de façon atomique et idempotente, puis publie l'événement Kafka.
     */
    @Transactional
    public RedeemPromoResponse redeemPromo(RedeemPromoRequest request) {
        String idempotencyKey = request.idempotencyKey().trim();
        Optional<PromoRedemption> existing = promoRedemptionRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            PromoRedemption savedRedemption = existing.get();
            return new RedeemPromoResponse(
                    savedRedemption.getEventId(),
                    savedRedemption.getIdempotencyKey(),
                    savedRedemption.getPromoCode(),
                    true,
                    true,
                    savedRedemption.getUnitPrice(),
                    savedRedemption.getDiscountAmount(),
                    savedRedemption.getFinalTotal()
            );
        }

        BigDecimal unitPrice = request.unitPrice().setScale(2, RoundingMode.HALF_UP);
        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(request.quantity())).setScale(2, RoundingMode.HALF_UP);
        BigDecimal zeroDiscount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        String normalizedCode = normalizeCode(request.promoCode());

        Optional<PromoCode> promoOpt = promoCodeRepository.findByCode(normalizedCode);
        if (promoOpt.isEmpty()) {
            return new RedeemPromoResponse(null, idempotencyKey, normalizedCode, false, false, unitPrice, zeroDiscount, subtotal);
        }

        PromoCode promo = promoOpt.get();
        Instant now = Instant.now(clock);
        int updatedRows = promoCodeRepository.incrementUsedCountIfEligible(normalizedCode, now);
        if (updatedRows == 0) {
            return new RedeemPromoResponse(null, idempotencyKey, normalizedCode, false, false, unitPrice, zeroDiscount, subtotal);
        }

        BigDecimal discount = computeDiscount(subtotal, promo.getPercentage());
        BigDecimal total = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);
        UUID eventId = UUID.randomUUID();

        PromoRedemption redemption = new PromoRedemption(
                idempotencyKey,
                request.bookingId(),
                normalizedCode,
                eventId,
                request.quantity(),
                unitPrice,
                discount,
                total,
                now
        );

        try {
            promoRedemptionRepository.saveAndFlush(redemption);
        } catch (DataIntegrityViolationException ex) {
            PromoRedemption concurrentSaved = promoRedemptionRepository.findByIdempotencyKey(idempotencyKey)
                    .orElseThrow(() -> ex);
            return new RedeemPromoResponse(
                    concurrentSaved.getEventId(),
                    concurrentSaved.getIdempotencyKey(),
                    concurrentSaved.getPromoCode(),
                    true,
                    true,
                    concurrentSaved.getUnitPrice(),
                    concurrentSaved.getDiscountAmount(),
                    concurrentSaved.getFinalTotal()
            );
        }

        publishPromoRedeemed(
                eventId,
                now,
                normalizedCode,
                request.bookingId(),
                request.quantity(),
                discount,
                total
        );

        return new RedeemPromoResponse(
                eventId,
                idempotencyKey,
                normalizedCode,
                true,
                false,
                unitPrice,
                discount,
                total
        );
    }

    private BigDecimal computeDiscount(BigDecimal subtotal, BigDecimal percentage) {
        BigDecimal discount = subtotal.multiply(percentage)
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        if (discount.compareTo(subtotal) > 0) {
            return subtotal;
        }
        return discount;
    }

    private void publishPromoRedeemed(
            UUID eventId,
            Instant occurredAt,
            String promoCode,
            String bookingId,
            int quantity,
            BigDecimal discount,
            BigDecimal total
    ) {
        if (kafkaTemplate == null) {
            return;
        }
        String safeBookingId = bookingId == null ? "" : escapeJson(bookingId);
        String payload = String.format(
                Locale.ROOT,
                "{\"eventId\":\"%s\",\"eventVersion\":%d,\"eventType\":\"%s\",\"occurredAt\":\"%s\",\"data\":{\"promoCode\":\"%s\",\"bookingId\":\"%s\",\"quantity\":%d,\"discount\":%s,\"total\":%s}}",
                eventId,
                EVENT_VERSION,
                EVENT_TYPE_PROMO_REDEEMED,
                occurredAt.toString(),
                escapeJson(promoCode),
                safeBookingId,
                quantity,
                discount.toPlainString(),
                total.toPlainString()
        );
        try {
            kafkaTemplate.send(TOPIC_PROMO_REDEEMED, promoCode, payload);
        } catch (Exception ex) {
            log.warn("Unable to publish {} for promoCode={}: {}", TOPIC_PROMO_REDEEMED, promoCode, ex.getMessage());
        }
    }

    private String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String normalizeCode(String rawCode) {
        return rawCode.trim().toUpperCase(Locale.ROOT);
    }

    private PromoCodeResponse toResponse(PromoCode promo) {
        return new PromoCodeResponse(
                promo.getId(),
                promo.getCode(),
                promo.getPercentage(),
                promo.getValidFrom(),
                promo.getValidTo(),
                promo.getMaxUses(),
                promo.getUsedCount()
        );
    }
}