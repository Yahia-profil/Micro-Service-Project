package com.ticketflow.pricingservice.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PromoCodeResponse(
        Long id,
        String code,
        BigDecimal percentage,
        Instant validFrom,
        Instant validTo,
        int maxUses,
        int usedCount
) {
}