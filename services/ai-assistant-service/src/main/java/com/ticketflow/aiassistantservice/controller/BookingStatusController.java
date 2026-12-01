package com.ticketflow.aiassistantservice.controller;

import com.ticketflow.aiassistantservice.client.ReadOnlyCatalogueBookingClient;
import jakarta.validation.constraints.Positive;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = {"assistant.booking-lookup.enabled", "assistant.enabled"}, havingValue = "true")
class BookingStatusController {

    private final ReadOnlyCatalogueBookingClient bookings;
    private final JwtDecoder decoder;
    private final String audience;

    @Autowired
    BookingStatusController(ReadOnlyCatalogueBookingClient bookings,
                            @Value("${assistant.auth.issuer-uri}") String issuer,
                            @Value("${assistant.auth.audience}") String audience) {
        this(bookings, JwtDecoders.<JwtDecoder>fromIssuerLocation(issuer), audience);
    }

    BookingStatusController(ReadOnlyCatalogueBookingClient bookings, JwtDecoder decoder, String audience) {
        if (audience.isBlank()) {
            throw new IllegalArgumentException("assistant.auth.audience must be configured");
        }
        this.bookings = bookings;
        this.decoder = decoder;
        this.audience = audience;
    }

    @GetMapping("/api/assistant/bookings/{bookingId}/status")
    BookingStatus status(@PathVariable @Positive Long bookingId,
                         @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        long customerId = authenticate(authorization);
        try {
            return bookings.findBookingById(bookingId)
                    .filter(booking -> Long.valueOf(customerId).equals(booking.customerId()))
                    .map(booking -> new BookingStatus(booking.id(), booking.status()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Booking service unavailable");
        }
    }

    private long authenticate(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        try {
            Jwt jwt = decoder.decode(authorization.substring(7));
            Object customerClaim = jwt.getClaims().get("customer_id");
            if (jwt.getExpiresAt() != null && jwt.getAudience() != null && jwt.getAudience().contains(audience)
                    && customerClaim instanceof Number number
                    && (number instanceof Long || number instanceof Integer) && number.longValue() > 0) {
                return number.longValue();
            }
        } catch (JwtException | IllegalArgumentException ignored) {
            // Avoid disclosing token validation details.
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }

    record BookingStatus(Long bookingId, String status) {}
}
