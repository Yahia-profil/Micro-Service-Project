package com.ticketflow.pricingservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record RedeemPromoRequest(
        @NotBlank(message = "idempotencyKey is required")
        @Size(max = 120) String idempotencyKey,
        @NotBlank @Size(max = 120) String bookingId,
        @NotBlank(message = "promoCode is required")
        @Size(max = 50) String promoCode,
        @NotNull(message = "unitPrice is required")
        @DecimalMin(value = "0.00", inclusive = true, message = "unitPrice must be >= 0")
        @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
        @Min(value = 1, message = "quantity must be >= 1")
        int quantity
) {
}
