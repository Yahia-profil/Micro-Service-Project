package com.ticketflow.pricingservice.dto;

import java.math.BigDecimal;

public record QuoteResponse(
        BigDecimal unitPrice,
        BigDecimal discount,
        BigDecimal total,
        boolean promoApplied
) {
}