package com.ticketflow.pricingservice.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "promo_redemptions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_promo_redemption_key", columnNames = "idempotency_key"),
                @UniqueConstraint(name = "uk_promo_redemption_booking", columnNames = "booking_id")
        }
)
public class PromoRedemption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false, length = 120)
    private String idempotencyKey;

    @Column(name = "booking_id", nullable = false, length = 120)
    private String bookingId;

    @Column(name = "promo_code", nullable = false, length = 50)
    private String promoCode;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "discount_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal discountAmount;

    @Column(name = "final_total", nullable = false, precision = 12, scale = 2)
    private BigDecimal finalTotal;

    @Column(name = "redeemed_at", nullable = false)
    private Instant redeemedAt;

    private boolean published;

    public void markPublished() {
        published = true;
    }

    protected PromoRedemption() {
    }

    public PromoRedemption(
            String idempotencyKey,
            String bookingId,
            String promoCode,
            UUID eventId,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal discountAmount,
            BigDecimal finalTotal,
            Instant redeemedAt
    ) {
        this.idempotencyKey = idempotencyKey;
        this.bookingId = bookingId;
        this.promoCode = promoCode;
        this.eventId = eventId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.discountAmount = discountAmount;
        this.finalTotal = finalTotal;
        this.redeemedAt = redeemedAt;
    }

    public Long getId() {
        return id;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getBookingId() {
        return bookingId;
    }

    public String getPromoCode() {
        return promoCode;
    }

    public UUID getEventId() {
        return eventId;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public BigDecimal getFinalTotal() {
        return finalTotal;
    }

    public Instant getRedeemedAt() {
        return redeemedAt;
    }
}
