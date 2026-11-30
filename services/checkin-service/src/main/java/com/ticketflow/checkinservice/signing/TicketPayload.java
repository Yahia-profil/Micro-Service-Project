package com.ticketflow.checkinservice.signing;

import java.time.Instant;

/** What a QR code carries. No personal data (no customer id, name or e-mail). */
public record TicketPayload(Long bookingId, Long eventId, String ticketCode, Instant issuedAt) {
}
