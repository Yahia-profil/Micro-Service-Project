package com.ticketflow.ticketservice.dto;

import com.ticketflow.ticketservice.entities.Ticket;
import java.time.Instant;

public record TicketResponse(
        Long bookingId,
        Long eventId,
        Long customerId,
        String code,
        String qrPayload,
        Instant issuedAt) {

    public static TicketResponse from(Ticket t) {
        return new TicketResponse(t.getBookingId(), t.getEventId(), t.getCustomerId(), t.getCode(),
                t.getQrPayload(), t.getIssuedAt());
    }
}
