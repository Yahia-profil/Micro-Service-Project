package com.ticketflow.checkinservice.service;

import com.ticketflow.checkinservice.entities.RevokedBooking;
import com.ticketflow.checkinservice.events.BookingCancelledEvent;
import com.ticketflow.checkinservice.repos.RevokedBookingRepo;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Records cancelled bookings; idempotent (one row per bookingId, replays and concurrent deliveries are harmless). */
@Service
public class RevocationService {

    private final RevokedBookingRepo revoked;

    public RevocationService(RevokedBookingRepo revoked) {
        this.revoked = revoked;
    }

    /** Returns true when this message recorded the cancellation, false when it was already known. */
    public boolean record(BookingCancelledEvent event) {
        if (revoked.existsByBookingId(event.bookingId())) {
            return false;
        }
        try {
            Instant cancelledAt = event.occurredAt() != null ? event.occurredAt() : Instant.now();
            revoked.saveAndFlush(new RevokedBooking(event.bookingId(), event.eventId(), cancelledAt));
            return true;
        } catch (DataIntegrityViolationException duplicate) {
            return false; // a concurrent delivery recorded it first
        }
    }

    public boolean isRevoked(Long bookingId) {
        return revoked.existsByBookingId(bookingId);
    }
}
