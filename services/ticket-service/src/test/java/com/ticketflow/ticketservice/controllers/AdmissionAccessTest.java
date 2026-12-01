package com.ticketflow.ticketservice.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;


import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.service.TicketQueryService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.server.ResponseStatusException;

class AdmissionAccessTest {
    @Test
    void allowsOnlyTheTicketOwner() {
        JwtDecoder decoder = mock(JwtDecoder.class);
        var service = mock(TicketQueryService.class);
        Ticket entity = mock(Ticket.class);
        when(entity.getCustomerId()).thenReturn(42L);
        when(service.byBookingId(7L)).thenReturn(entity);
        TicketController controller = new TicketController(service, Optional.of(new AdmissionAccess(decoder, "ticketflow")));
        when(decoder.decode("owner")).thenReturn(token("ticketflow", 42L));
        when(decoder.decode("other")).thenReturn(token("ticketflow", 43L));
        when(decoder.decode("wrong-audience")).thenReturn(token("other", 42L));
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> controller.byBooking(7L, null)).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> controller.byBooking(7L, "Bearer wrong-audience")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.byBooking(7L, "Bearer other")).getStatusCode());
        assertEquals(42L, controller.byBooking(7L, "Bearer owner").customerId());
    }

    private static Jwt token(String audience, Long customer) {
        return Jwt.withTokenValue("test").header("alg", "RS256")
                .expiresAt(Instant.now().plusSeconds(60)).claim("aud", List.of(audience))
                .claim("customer_id", customer).build();
    }
}
