package com.ticketflow.checkinservice.service;

import com.ticketflow.checkinservice.dto.CheckInRequest;
import com.ticketflow.checkinservice.entities.CheckIn;
import com.ticketflow.checkinservice.events.CheckInEventPublisher;
import com.ticketflow.checkinservice.events.TicketCheckedInEvent;
import com.ticketflow.checkinservice.exceptions.AlreadyCheckedInException;
import com.ticketflow.checkinservice.exceptions.CheckInNotFoundException;
import com.ticketflow.checkinservice.exceptions.TicketRejectedException;
import com.ticketflow.checkinservice.exceptions.TicketRejectedException.Reason;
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
 *   <li>event, when the gate sends one: a genuine ticket for another event is rejected (WRONG_EVENT, 422);</li>
 *   <li>first use: the unique constraint on the ticket code lets it in once; every later scan, even a
 *       concurrent one at another gate, gets ALREADY_CHECKED_IN with the first scan's time and gate.</li>
 * </ol>
 */
@Service
public class CheckInService {

    private final CheckInRepo checkIns;
    private final TicketSigner signer;
    private final CheckInEventPublisher publisher;
    private final TransactionTemplate tx;

    public CheckInService(CheckInRepo checkIns, TicketSigner signer, CheckInEventPublisher publisher,
                          TransactionTemplate tx) {
        this.checkIns = checkIns;
        this.signer = signer;
        this.publisher = publisher;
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
        if (request.eventId() != null && !ticket.eventId().equals(request.eventId())) {
            throw new TicketRejectedException(Reason.WRONG_EVENT,
                    "Ticket " + ticket.ticketCode() + " is for another event");
        }
        checkIns.findByTicketCode(ticket.ticketCode()).ifPresent(first -> {
            throw new AlreadyCheckedInException(first);
        });
        try {
            CheckIn admitted = tx.execute(status -> checkIns.saveAndFlush(new CheckIn(ticket.ticketCode(),
                    ticket.bookingId(), ticket.eventId(), request.gate(),
                    Instant.now().truncatedTo(ChronoUnit.MILLIS))));
            // Published after the commit: a message never announces an entry that was rolled back.
            publisher.ticketCheckedIn(TicketCheckedInEvent.of(admitted));
            return admitted;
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
