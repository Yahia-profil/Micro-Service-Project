package com.ticketflow.ticketservice.service;

import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.events.BookingConfirmedEvent;
import com.ticketflow.ticketservice.events.TicketIssuedEvent;
import com.ticketflow.ticketservice.exceptions.BookingCancelledException;
import com.ticketflow.ticketservice.exceptions.TicketConflictException;
import com.ticketflow.ticketservice.outbox.Outbox;
import com.ticketflow.ticketservice.repos.TicketRepo;
import com.ticketflow.ticketservice.signing.TicketPayload;
import com.ticketflow.ticketservice.signing.TicketSigner;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Handles {@code ticketflow.booking.confirmed} (BookingConfirmedListener and the local simulation call {@link #issue}).
 * <p>
 * Idempotent: the unique constraint on bookingId is the source of truth. A replay with the same
 * content returns the existing ticket and writes nothing; a replay with another event or customer is
 * a conflict. Two concurrent deliveries of the same message also give ONE ticket: the loser of the
 * insert race reads the winner's ticket.
 * <p>
 * The {@code TicketIssued} message is written to the outbox in the SAME transaction as the ticket, so it
 * is published (by OutboxRelay, retried until Kafka acknowledges it) if and only if the ticket exists.
 * <p>
 * A booking already cancelled gets no ticket; if the cancellation is recorded while the ticket is being
 * issued, the ticket is revoked right after its commit (see {@link TicketRevoker}).
 */
@Service
public class TicketIssuer {

    /** Outcome of a delivery: the ticket, and whether this delivery created it. */
    public record IssueResult(Ticket ticket, boolean created) {
    }

    private static final int MAX_CODE_ATTEMPTS = 3;

    private final TicketRepo tickets;
    private final TicketSigner signer;
    private final TicketCodeGenerator codes;
    private final TicketRevoker revoker;
    private final Outbox outbox;
    private final TransactionTemplate tx;

    public TicketIssuer(TicketRepo tickets, TicketSigner signer, TicketCodeGenerator codes, TicketRevoker revoker,
                        Outbox outbox, TransactionTemplate tx) {
        this.tickets = tickets;
        this.signer = signer;
        this.codes = codes;
        this.revoker = revoker;
        this.outbox = outbox;
        this.tx = tx;
    }

    public IssueResult issue(BookingConfirmedEvent event) {
        Optional<Ticket> existing = tickets.findByBookingId(event.bookingId());
        if (existing.isPresent()) {
            return replay(existing.get(), event);
        }
        for (int attempt = 1; attempt <= MAX_CODE_ATTEMPTS; attempt++) {
            try {
                Ticket created = tx.execute(status -> {
                    if (revoker.isCancelled(event.bookingId())) {
                        throw new BookingCancelledException(event.bookingId());
                    }
                    Ticket ticket = tickets.saveAndFlush(newTicket(event));
                    TicketIssuedEvent issued = TicketIssuedEvent.of(ticket);
                    outbox.enqueue(TicketIssuedEvent.TOPIC, ticket.getBookingId().toString(), issued.eventId(),
                            issued.eventType(), issued);
                    return ticket;
                });
                // Checked AFTER our commit: a cancellation committed meanwhile did not see our ticket.
                if (revoker.isCancelled(event.bookingId())) {
                    created = revoker.revokeIfIssued(event.bookingId()).orElse(created);
                }
                return new IssueResult(created, true);
            } catch (DataIntegrityViolationException duplicate) {
                Optional<Ticket> winner = tickets.findByBookingId(event.bookingId());
                if (winner.isPresent()) {
                    return replay(winner.get(), event); // a concurrent delivery created it first
                }
                // otherwise the random code collided with another ticket's: draw a new one
            }
        }
        throw new IllegalStateException("Could not generate a unique ticket code");
    }

    private Ticket newTicket(BookingConfirmedEvent event) {
        String code = codes.next();
        // Truncated to milliseconds so the value signed in the QR is exactly the value stored.
        Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        BookingConfirmedEvent.Payload booking = event.payload();
        String qr = signer.sign(new TicketPayload(event.bookingId(), booking.eventId(), code, issuedAt));
        return new Ticket(event.bookingId(), booking.eventId(), booking.customerId(), code, qr, issuedAt);
    }

    private IssueResult replay(Ticket ticket, BookingConfirmedEvent event) {
        BookingConfirmedEvent.Payload booking = event.payload();
        if (!ticket.getEventId().equals(booking.eventId()) || !ticket.getCustomerId().equals(booking.customerId())) {
            throw new TicketConflictException("Booking " + event.bookingId()
                    + " already has a ticket for another event or customer");
        }
        return new IssueResult(ticket, false);
    }
}
