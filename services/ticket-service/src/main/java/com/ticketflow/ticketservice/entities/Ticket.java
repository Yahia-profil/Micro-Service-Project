package com.ticketflow.ticketservice.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * One ticket per booking: the unique constraint on booking_id makes a replayed message harmless.
 * A ticket whose booking was cancelled is kept but REVOKED ({@code revokedAt} set): it no longer opens
 * the door (checkin-service learns the cancellation from ticketflow.booking.cancelled).
 */
@Entity
@Table(name = "tickets", uniqueConstraints = {
        @UniqueConstraint(name = "uk_tickets_booking_id", columnNames = "booking_id"),
        @UniqueConstraint(name = "uk_tickets_code", columnNames = "code")})
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false)
    private Long bookingId;

    @Column(nullable = false)
    private Long eventId;

    @Column(nullable = false)
    private Long customerId;

    @Column(nullable = false, length = 20)
    private String code;

    @Column(nullable = false, length = 512)
    private String qrPayload;

    @Column(nullable = false, updatable = false)
    private Instant issuedAt;

    private Instant revokedAt;

    protected Ticket() { // required by JPA
    }

    public Ticket(Long bookingId, Long eventId, Long customerId, String code, String qrPayload, Instant issuedAt) {
        this.bookingId = bookingId;
        this.eventId = eventId;
        this.customerId = customerId;
        this.code = code;
        this.qrPayload = qrPayload;
        this.issuedAt = issuedAt;
    }

    /** Idempotent: the first revocation time is kept. */
    public void revoke(Instant at) {
        if (revokedAt == null) {
            revokedAt = at;
        }
    }

    public boolean isRevoked() { return revokedAt != null; }

    public Long getId() { return id; }
    public Long getBookingId() { return bookingId; }
    public Long getEventId() { return eventId; }
    public Long getCustomerId() { return customerId; }
    public String getCode() { return code; }
    public String getQrPayload() { return qrPayload; }
    public Instant getIssuedAt() { return issuedAt; }
    public Instant getRevokedAt() { return revokedAt; }
}
