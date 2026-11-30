package com.ticketflow.pricingservice.service;

import com.ticketflow.pricingservice.dto.PromoCodeRequest;
import com.ticketflow.pricingservice.dto.PromoCodeResponse;
import com.ticketflow.pricingservice.dto.QuoteRequest;
import com.ticketflow.pricingservice.dto.QuoteResponse;
import com.ticketflow.pricingservice.model.PromoCode;
import com.ticketflow.pricingservice.repository.PromoCodeRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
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

    public static final String TOPIC_PROMO_REDEEMED = "promo.redeemed.v1";
    private static final Logger log = LoggerFactory.getLogger(PricingService.class);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PromoCodeRepository promoCodeRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Clock clock;

    public PricingService(
            PromoCodeRepository promoCodeRepository,
            ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider,
            Clock clock
    ) {
        this.promoCodeRepository = promoCodeRepository;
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

    @Transactional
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

        promo.setUsedCount(promo.getUsedCount() + 1);
        promoCodeRepository.save(promo);

        BigDecimal discount = subtotal.multiply(promo.getPercentage())
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        if (discount.compareTo(subtotal) > 0) {
            discount = subtotal;
        }
        BigDecimal total = subtotal.subtract(discount).setScale(2, RoundingMode.HALF_UP);

        publishPromoRedeemed(request.eventId(), promo.getCode(), request.quantity(), discount, total);

        return new QuoteResponse(unitPrice, discount, total, true);
    }

    private void publishPromoRedeemed(
            Long eventId,
            String code,
            int quantity,
            BigDecimal discount,
            BigDecimal total
    ) {
        if (kafkaTemplate == null) {
            return;
        }
        String payload = String.format(
                Locale.ROOT,
                "{\"eventId\":%d,\"promoCode\":\"%s\",\"quantity\":%d,\"discount\":%s,\"total\":%s}",
                eventId,
                code,
                quantity,
                discount.toPlainString(),
                total.toPlainString()
        );
        try {
            kafkaTemplate.send(TOPIC_PROMO_REDEEMED, code, payload);
        } catch (Exception ex) {
            log.warn("Unable to publish {} for promoCode={}: {}", TOPIC_PROMO_REDEEMED, code, ex.getMessage());
        }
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