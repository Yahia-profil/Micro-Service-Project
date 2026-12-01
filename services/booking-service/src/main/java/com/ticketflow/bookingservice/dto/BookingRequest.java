package com.ticketflow.bookingservice.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * A reservation request. {@code unitPrice} is echoed by the caller, as in the TP4
 * contract; {@code idempotencyKey} makes replays safe (rule of management 5).
 */
public record BookingRequest(
        @NotNull Long eventId,
        @NotNull Long customerId,
        @Min(value = 1, message = "quantity must be at least 1")
        int quantity,
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2)
        BigDecimal unitPrice,
        @Size(max = 64) String idempotencyKey,
        @Size(max = 50) String promoCode) {
    public BookingRequest(Long eventId, Long customerId, int quantity, BigDecimal unitPrice, String idempotencyKey) {
        this(eventId, customerId, quantity, unitPrice, idempotencyKey, null);
    }
}
