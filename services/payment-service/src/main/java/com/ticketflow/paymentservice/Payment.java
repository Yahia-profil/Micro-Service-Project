package com.ticketflow.paymentservice;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
class Payment {
    enum Outcome { APPROVED, DECLINED, UNAVAILABLE }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(nullable = false, unique = true, length = 128)
    String idempotencyKey;
    @Column(nullable = false)
    Long bookingId;
    @Column(nullable = false)
    Long customerId;
    @Column(nullable = false, precision = 16, scale = 2)
    BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    Outcome status;
    @Column(nullable = false)
    UUID eventId;
    @Column(nullable = false)
    Instant createdAt;
    boolean published;
    boolean closedWithoutPayment;

    protected Payment() {}

    Payment(Long bookingId, Long customerId, BigDecimal amount, String key, Outcome outcome) {
        this.bookingId = bookingId;
        this.customerId = customerId;
        this.amount = amount;
        this.idempotencyKey = key;
        this.status = outcome;
        this.eventId = UUID.randomUUID();
        this.createdAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
    }

    String providerRef() {
        return "SIM-" + eventId;
    }
}
