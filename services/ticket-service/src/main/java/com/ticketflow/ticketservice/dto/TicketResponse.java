package com.ticketflow.ticketservice.dto;

import com.ticketflow.ticketservice.entities.Ticket;
import java.time.Instant;

/** {@code status} VALID or REVOKED; a revoked ticket no longer exposes its qrPayload (null). */
public record TicketResponse(
        Long bookingId,
        Long eventId,
        Long customerId,
        String code,
        String status,
        String qrPayload,
        Instant issuedAt,
        Instant revokedAt) {

    public static TicketResponse from(Ticket t) {
        return new TicketResponse(t.getBookingId(), t.getEventId(), t.getCustomerId(), t.getCode(),
                t.isRevoked() ? "REVOKED" : "VALID", t.isRevoked() ? null : t.getQrPayload(), t.getIssuedAt(),
                t.getRevokedAt());
    }
}
