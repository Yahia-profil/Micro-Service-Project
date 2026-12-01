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
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PricingService {

    public static final String TOPIC_PROMO_REDEEMED = "ticketflow.promo.redeemed";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PromoCodeRepository promoCodeRepository;
    private final PromoRedemptionRepository promoRedemptionRepository;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public PricingService(
            PromoCodeRepository promoCodeRepository,
            PromoRedemptionRepository promoRedemptionRepository,
            TransactionTemplate transactions,
            Clock clock
    ) {
        this.promoCodeRepository = promoCodeRepository;
        this.promoRedemptionRepository = promoRedemptionRepository;
        this.transactions = transactions;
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

    public RedeemPromoResponse redeemPromo(RedeemPromoRequest request) {
        try {
            return Objects.requireNonNull(transactions.execute(status -> redeemInTransaction(request)));
        } catch (DataIntegrityViolationException exception) {
            // The failed transaction has rolled back its quota increment before this read.
            return existingRedemption(request).orElseThrow(() -> exception);
        }
    }

    private RedeemPromoResponse redeemInTransaction(RedeemPromoRequest request) {
        Optional<RedeemPromoResponse> replay = existingRedemption(request);
        if (replay.isPresent()) {
            return replay.get();
        }

        String key = request.idempotencyKey().trim();
        String code = normalizeCode(request.promoCode());
        BigDecimal unitPrice = request.unitPrice().setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(request.quantity()));
        if (subtotal.precision() > 12) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The line total exceeds the supported amount");
        }
        Instant now = Instant.now(clock);
        Optional<PromoCode> promo = promoCodeRepository.findByCode(code);
        if (promo.isEmpty() || promoCodeRepository.incrementUsedCountIfEligible(code, now) == 0) {
            // A concurrent request may have used the last available slot with this key.
            return existingRedemption(request).orElseGet(() -> new RedeemPromoResponse(
                    null, key, code, false, false, unitPrice, BigDecimal.ZERO.setScale(2), subtotal));
        }

        BigDecimal discount = computeDiscount(subtotal, promo.get().getPercentage());
        PromoRedemption redemption = promoRedemptionRepository.saveAndFlush(new PromoRedemption(
                key, request.bookingId().trim(), code, UUID.randomUUID(), request.quantity(),
                unitPrice, discount, subtotal.subtract(discount), now));
        return toRedemptionResponse(redemption, false);
    }

    private Optional<RedeemPromoResponse> existingRedemption(RedeemPromoRequest request) {
        Optional<PromoRedemption> stored = promoRedemptionRepository.findByIdempotencyKey(request.idempotencyKey().trim())
                .or(() -> promoRedemptionRepository.findByBookingId(request.bookingId().trim()));
        return stored.map(redemption -> {
            if (!redemption.getIdempotencyKey().equals(request.idempotencyKey().trim())
                    || !redemption.getBookingId().equals(request.bookingId().trim())
                    || !redemption.getPromoCode().equals(normalizeCode(request.promoCode()))
                    || redemption.getQuantity() != request.quantity()
                    || redemption.getUnitPrice().compareTo(request.unitPrice()) != 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "The reservation or idempotency key belongs to another redemption");
            }
            return toRedemptionResponse(redemption, true);
        });
    }

    private RedeemPromoResponse toRedemptionResponse(PromoRedemption redemption, boolean replayed) {
        return new RedeemPromoResponse(redemption.getEventId(), redemption.getIdempotencyKey(),
                redemption.getPromoCode(), true, replayed, redemption.getUnitPrice(),
                redemption.getDiscountAmount(), redemption.getFinalTotal());
    }

    private BigDecimal computeDiscount(BigDecimal subtotal, BigDecimal percentage) {
        BigDecimal discount = subtotal.multiply(percentage)
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        if (discount.compareTo(subtotal) > 0) {
            return subtotal;
        }
        return discount;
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
