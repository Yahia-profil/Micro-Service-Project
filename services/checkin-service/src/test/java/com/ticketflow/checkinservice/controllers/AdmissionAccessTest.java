package com.ticketflow.checkinservice.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ticketflow.checkinservice.service.CheckInService;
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
    void requiresTheCheckInAgentRole() {
        JwtDecoder decoder = mock(JwtDecoder.class);
        var service = mock(CheckInService.class);
        var controller = new CheckInController(service, Optional.of(new AdmissionAccess(decoder, "ticketflow")));
        when(decoder.decode("customer")).thenReturn(token("ticketflow", List.of("customer")));
        when(decoder.decode("agent")).thenReturn(token("ticketflow", List.of("checkin-agent")));
        when(decoder.decode("wrong-audience")).thenReturn(token("other", List.of("checkin-agent")));
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> controller.byEvent(7L, null)).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> controller.byEvent(7L, "Bearer wrong-audience")).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> controller.byEvent(7L, "Bearer customer")).getStatusCode());
        verifyNoInteractions(service);
        assertEquals(List.of(), controller.byEvent(7L, "Bearer agent"));
        verify(service).byEvent(7L);
    }

    private static Jwt token(String audience, List<String> roles) {
        return Jwt.withTokenValue("test").header("alg", "RS256")
                .expiresAt(Instant.now().plusSeconds(60)).claim("aud", List.of(audience))
                .claim("roles", roles).build();
    }
}
