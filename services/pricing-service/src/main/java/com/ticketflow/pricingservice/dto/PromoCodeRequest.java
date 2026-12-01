package com.ticketflow.pricingservice.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

public record PromoCodeRequest(
        @NotBlank @Size(max = 50) String code,
        @NotNull @DecimalMin(value = "0.01") @DecimalMax(value = "100.00") BigDecimal percentage,
        @NotNull Instant validFrom,
        @NotNull Instant validTo,
        @Min(1) int maxUses
) {
}