package com.ticketflow.checkinservice.service;

import com.ticketflow.checkinservice.dto.CheckInRequest;
import com.ticketflow.checkinservice.entities.CheckIn;
import com.ticketflow.checkinservice.events.RevocationCatchUp;
import com.ticketflow.checkinservice.events.TicketCheckedInEvent;
import com.ticketflow.checkinservice.exceptions.AlreadyCheckedInException;
import com.ticketflow.checkinservice.exceptions.CheckInNotFoundException;
import com.ticketflow.checkinservice.exceptions.RevocationsNotReadyException;
import com.ticketflow.checkinservice.exceptions.TicketRejectedException;
import com.ticketflow.checkinservice.exceptions.TicketRejectedException.Reason;
import com.ticketflow.checkinservice.outbox.Outbox;
import com.ticketflow.checkinservice.repos.CheckInRepo;
import com.ticketflow.checkinservice.signing.InvalidTicketSignatureException;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Admits a ticket at the entrance. The QR is verified LOCALLY (HMAC, no call to ticket-service), so
 * the door keeps working when ticket-service is down. Checks, in order:
 * <ol>
 *   <li>signature and format: a forged or damaged QR is rejected (INVALID_TICKET, 400);</li>
 *   <li>revocation: while the list of cancelled bookings is still being rebuilt after a start, nothing
 *       is admitted (REVOCATIONS_NOT_READY, 503); then a ticket whose booking (signed in the QR) was
 *       cancelled is refused (TICKET_REVOKED, 409);</li>
 *   <li>event, when the gate sends one: a genuine ticket for another event is rejected (WRONG_EVENT, 422);</li>
 *   <li>first use: the unique constraint on the ticket code lets it in once; every later scan, even a
 *       concurrent one at another gate, gets ALREADY_CHECKED_IN with the first scan's time and gate.</li>
 * </ol>
 * The entry and its {@code TicketCheckedIn} message are committed together (outbox); OutboxRelay
 * publishes the message and retries it until Kafka acknowledges it.
 */
@Service
public class CheckInService {

    private final CheckInRepo checkIns;
    private final TicketSigner signer;
    private final RevocationService revocations;
    private final RevocationCatchUp catchUp;
    private final Outbox outbox;
    private final TransactionTemplate tx;

    public CheckInService(CheckInRepo checkIns, TicketSigner signer, RevocationService revocations,
                          RevocationCatchUp catchUp, Outbox outbox, TransactionTemplate tx) {
        this.checkIns = checkIns;
        this.signer = signer;
        this.revocations = revocations;
        this.catchUp = catchUp;
        this.outbox = outbox;
        this.tx = tx;
    }

    public CheckIn admit(CheckInRequest request) {
        TicketPayload ticket;
        try {
            ticket = signer.verify(request.qrPayload());
        } catch (InvalidTicketSignatureException e) {
            // Deliberately vague for the caller: no hint on what to fix in a forgery.
            throw new TicketRejectedException(Reason.INVALID_TICKET, "This QR code is not a valid ticket");
        }
        if (!catchUp.isReady()) {
            throw new RevocationsNotReadyException();
        }
        if (revocations.isRevoked(ticket.bookingId())) {
            throw new TicketRejectedException(Reason.TICKET_REVOKED,
                    "Ticket " + ticket.ticketCode() + " was revoked: its booking was cancelled");
        }
        if (request.eventId() != null && !ticket.eventId().equals(request.eventId())) {
            throw new TicketRejectedException(Reason.WRONG_EVENT,
                    "Ticket " + ticket.ticketCode() + " is for another event");
        }
        checkIns.findByTicketCode(ticket.ticketCode()).ifPresent(first -> {
            throw new AlreadyCheckedInException(first);
        });
        try {
            return tx.execute(status -> {
                CheckIn admitted = checkIns.saveAndFlush(new CheckIn(ticket.ticketCode(), ticket.bookingId(),
                        ticket.eventId(), request.gate(), Instant.now().truncatedTo(ChronoUnit.MILLIS)));
                TicketCheckedInEvent message = TicketCheckedInEvent.of(admitted);
                outbox.enqueue(TicketCheckedInEvent.TOPIC, admitted.getBookingId().toString(), message.eventId(),
                        message.eventType(), message);
                return admitted;
            });
        } catch (DataIntegrityViolationException raceLost) {
            // Another gate admitted the same ticket a moment earlier.
            throw new AlreadyCheckedInException(checkIns.findByTicketCode(ticket.ticketCode())
                    .orElseThrow(() -> raceLost));
        }
    }

    /** Entries of one event, oldest first (empty list for an event nobody entered yet). */
    public List<CheckIn> byEvent(Long eventId) {
        return checkIns.findByEventIdOrderByCheckedInAtAscIdAsc(eventId);
    }

    public CheckIn byTicketCode(String ticketCode) {
        return checkIns.findByTicketCode(ticketCode).orElseThrow(
                () -> new CheckInNotFoundException("Ticket " + ticketCode + " has not been checked in"));
    }
}
