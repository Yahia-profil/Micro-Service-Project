package com.ticketflow.checkinservice.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;

/**
 * A cancelled booking, learnt from {@code ticketflow.booking.cancelled}: its ticket must no longer open
 * the door. Keyed by bookingId, which every QR carries (signed), so it applies whether the ticket was
 * issued before or after the cancellation, without asking ticket-service anything.
 */
@Entity
@Table(name = "revoked_bookings", uniqueConstraints =
        @UniqueConstraint(name = "uk_revoked_bookings_booking_id", columnNames = "booking_id"))
public class RevokedBooking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false, updatable = false)
    private Long bookingId;

    /** Envelope eventId of the first cancellation message received. */
    @Column(nullable = false, updatable = false)
    private UUID messageId;

    @Column(nullable = false, updatable = false)
    private Instant cancelledAt;

    protected RevokedBooking() { // required by JPA
    }

    public RevokedBooking(Long bookingId, UUID messageId, Instant cancelledAt) {
        this.bookingId = bookingId;
        this.messageId = messageId;
        this.cancelledAt = cancelledAt;
    }

    public Long getId() { return id; }
    public Long getBookingId() { return bookingId; }
    public UUID getMessageId() { return messageId; }
    public Instant getCancelledAt() { return cancelledAt; }
}
