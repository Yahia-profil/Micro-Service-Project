package com.ticketflow.ticketservice.controllers;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("secured")
class AdmissionAccess {
    private final JwtDecoder decoder;
    private final String audience;

    @Autowired
    AdmissionAccess(@Value("${ticketflow.auth.issuer-uri}") String issuer,
                    @Value("${ticketflow.auth.audience}") String audience) {
        this(JwtDecoders.<JwtDecoder>fromIssuerLocation(issuer), audience);
    }

    AdmissionAccess(JwtDecoder decoder, String audience) {
        if (audience.isBlank()) {
            throw new IllegalArgumentException("ticketflow.auth.audience must be configured");
        }
        this.decoder = decoder;
        this.audience = audience;
    }

    Long customerId(String authorization) {
        Object claim = authenticate(authorization).getClaims().get("customer_id");
        if ((claim instanceof Integer || claim instanceof Long) && ((Number) claim).longValue() > 0) {
            return ((Number) claim).longValue();
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    private Jwt authenticate(String authorization) {
        if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            try {
                Jwt jwt = decoder.decode(authorization.substring(7));
                if (jwt.getExpiresAt() != null && jwt.getAudience() != null && jwt.getAudience().contains(audience)) {
                    return jwt;
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                // Keep authentication failures indistinguishable.
            }
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
}
