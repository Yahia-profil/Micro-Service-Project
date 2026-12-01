package com.ticketflow.ticketservice.service;

import com.ticketflow.ticketservice.entities.BookingCancellation;
import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.events.BookingCancelledEvent;
import com.ticketflow.ticketservice.repos.BookingCancellationRepo;
import com.ticketflow.ticketservice.repos.TicketRepo;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Handles {@code ticketflow.booking.cancelled}. The cancellation is RECORDED first (one row per booking,
 * even without a ticket), then the ticket, if any, is revoked.
 * <p>
 * Race with {@link TicketIssuer}: each side commits its own row, THEN looks for the other's (the
 * cancellation looks for the ticket here, the issuer looks for the cancellation after its commit). At
 * least one of the two sees the other, so a cancelled booking never ends with a usable ticket.
 */
@Service
public class TicketRevoker {

    /** {@code firstNotice}: this message recorded the cancellation (false on a replay). */
    public record CancelResult(Long bookingId, boolean firstNotice, Optional<Ticket> revokedTicket) {
    }

    private final BookingCancellationRepo cancellations;
    private final TicketRepo tickets;
    private final TransactionTemplate tx;

    public TicketRevoker(BookingCancellationRepo cancellations, TicketRepo tickets, TransactionTemplate tx) {
        this.cancellations = cancellations;
        this.tickets = tickets;
        this.tx = tx;
    }

    public CancelResult cancel(BookingCancelledEvent event) {
        boolean firstNotice = false;
        if (!cancellations.existsByBookingId(event.bookingId())) {
            try {
                Instant cancelledAt = event.occurredAt() != null ? event.occurredAt() : Instant.now();
                tx.executeWithoutResult(status -> cancellations.saveAndFlush(
                        new BookingCancellation(event.bookingId(), event.eventId(), cancelledAt)));
                firstNotice = true;
            } catch (DataIntegrityViolationException duplicate) {
                // a concurrent delivery recorded it first
            }
        }
        return new CancelResult(event.bookingId(), firstNotice, revokeIfIssued(event.bookingId()));
    }

    /** Revokes the booking's ticket if there is one (idempotent); returns it. */
    public Optional<Ticket> revokeIfIssued(Long bookingId) {
        return tx.execute(status -> tickets.findByBookingId(bookingId).map(ticket -> {
            ticket.revoke(Instant.now().truncatedTo(ChronoUnit.MILLIS));
            return ticket;
        }));
    }

    public boolean isCancelled(Long bookingId) {
        return cancellations.existsByBookingId(bookingId);
    }
}
