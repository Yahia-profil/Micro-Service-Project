package com.ticketflow.ticketservice.dto;

import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.service.TicketRevoker.CancelResult;

/** Outcome of a simulated cancellation: {@code revokedTicketCode} is null when no ticket existed yet. */
public record CancellationResponse(Long bookingId, boolean firstNotice, String revokedTicketCode) {

    public static CancellationResponse from(CancelResult result) {
        return new CancellationResponse(result.bookingId(), result.firstNotice(),
                result.revokedTicket().map(Ticket::getCode).orElse(null));
    }
}
