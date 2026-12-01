package com.ticketflow.pricingservice.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record RedeemPromoResponse(
        UUID eventId,
        String idempotencyKey,
        String promoCode,
        boolean promoApplied,
        boolean idempotentReplay,
        BigDecimal unitPrice,
        BigDecimal discount,
        BigDecimal total
) {
}