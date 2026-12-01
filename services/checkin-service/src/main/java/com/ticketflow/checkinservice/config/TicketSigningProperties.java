package com.ticketflow.checkinservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code ticketflow.ticket.hmac-secret}: key of the HMAC-SHA256 signature of the qrPayload.
 * Provided at runtime only (TICKET_HMAC_SECRET); checked by {@code TicketSigner} at startup.
 */
@ConfigurationProperties(prefix = "ticketflow.ticket")
public record TicketSigningProperties(String hmacSecret) {
}
