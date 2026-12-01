package com.ticketflow.pricingservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record RedeemPromoRequest(
        @NotBlank(message = "idempotencyKey is required")
        String idempotencyKey,
        String bookingId,
        @NotBlank(message = "promoCode is required")
        String promoCode,
        @NotNull(message = "unitPrice is required")
        @DecimalMin(value = "0.00", inclusive = true, message = "unitPrice must be >= 0")
        BigDecimal unitPrice,
        @Min(value = 1, message = "quantity must be >= 1")
        int quantity
) {
}