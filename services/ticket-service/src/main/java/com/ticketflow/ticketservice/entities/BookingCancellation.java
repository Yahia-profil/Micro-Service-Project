package com.ticketflow.ticketservice.entities;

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
 * A booking cancelled by booking-service ({@code ticketflow.booking.cancelled}), recorded even when no
 * ticket exists yet: the two topics are not ordered with each other, so the cancellation may be read
 * before the confirmation. A later confirmation of this booking then issues nothing.
 */
@Entity
@Table(name = "booking_cancellations", uniqueConstraints =
        @UniqueConstraint(name = "uk_booking_cancellations_booking_id", columnNames = "booking_id"))
public class BookingCancellation {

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

    protected BookingCancellation() { // required by JPA
    }

    public BookingCancellation(Long bookingId, UUID messageId, Instant cancelledAt) {
        this.bookingId = bookingId;
        this.messageId = messageId;
        this.cancelledAt = cancelledAt;
    }

    public Long getId() { return id; }
    public Long getBookingId() { return bookingId; }
    public UUID getMessageId() { return messageId; }
    public Instant getCancelledAt() { return cancelledAt; }
}
