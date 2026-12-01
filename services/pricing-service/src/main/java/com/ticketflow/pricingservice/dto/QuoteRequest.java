package com.ticketflow.pricingservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record QuoteRequest(
        @NotNull Long eventId,
        @Min(1) int quantity,
        @NotNull @DecimalMin(value = "0.01") BigDecimal unitPrice,
        String promoCode
) {
}