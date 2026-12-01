package com.ticketflow.aiassistantservice.controller;

import com.ticketflow.aiassistantservice.client.ReadOnlyCatalogueBookingClient;
import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.AskRequest;
import com.ticketflow.aiassistantservice.service.AssistantService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BookingStatusControllerTest {
    private final ReadOnlyCatalogueBookingClient bookings = mock(ReadOnlyCatalogueBookingClient.class);
    private final JwtDecoder decoder = mock(JwtDecoder.class);
    private final BookingStatusController controller = new BookingStatusController(bookings, decoder, "ticketflow");

    @Test
    void returnsOnlyTheOwnersBookingStatus() {
        when(decoder.decode("token")).thenReturn(token("ticketflow"));
        when(bookings.findBookingById(7L)).thenReturn(Optional.of(new BookingSummary(7L, "CONFIRMED", 4L, 2, 42L)));
        assertThat(controller.status(7L, "Bearer token")).isEqualTo(new BookingStatusController.BookingStatus(7L, "CONFIRMED"));
    }

    @Test
    void bookingQuestionUsesOwnershipCheckWithoutSendingBookingToTheLlm() {
        var catalogue = mock(AssistantService.class);
        var assistant = new AssistantController(catalogue, Optional.of(controller));
        when(decoder.decode("token")).thenReturn(token("ticketflow"));
        when(bookings.findBookingById(7L)).thenReturn(Optional.of(new BookingSummary(7L, "CONFIRMED", 4L, 2, 42L)));

        assertThat(assistant.ask(new AskRequest("Quel est le statut de ma réservation #7 ?"), "Bearer token")
                .getBody().answer()).contains("#7", "CONFIRMED");
        assertThat(assertThrows(ResponseStatusException.class,
                () -> assistant.ask(new AskRequest("Quel est le statut de ma réservation #7 ?"), null))
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(catalogue);
    }

    @Test
    void hidesAnotherCustomersBooking() {
        when(decoder.decode("token")).thenReturn(token("ticketflow"));
        when(bookings.findBookingById(7L)).thenReturn(Optional.of(new BookingSummary(7L, "CONFIRMED", 4L, 2, 43L)));
        assertThat(assertThrows(ResponseStatusException.class, () -> controller.status(7L, "Bearer token"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void rejectsMissingAndInvalidCredentialsBeforeAccessingBooking() {
        when(decoder.decode("wrong-audience")).thenReturn(token("another-service"));
        when(decoder.decode("invalid")).thenThrow(new BadJwtException("invalid signature"));
        for (String header : new String[]{null, "Bearer wrong-audience", "Bearer invalid"}) {
            assertThat(assertThrows(ResponseStatusException.class, () -> controller.status(7L, header))
                    .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        verifyNoInteractions(bookings);
    }

    @Test
    void returnsServiceUnavailableWhenBookingCannotBeReached() {
        when(decoder.decode("token")).thenReturn(token("ticketflow"));
        when(bookings.findBookingById(7L)).thenThrow(new IllegalStateException("connection refused"));
        assertThat(assertThrows(ResponseStatusException.class, () -> controller.status(7L, "Bearer token"))
                .getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    private static Jwt token(String audience) {
        return Jwt.withTokenValue("token").header("alg", "RS256")
                .expiresAt(Instant.now().plusSeconds(60)).claim("aud", List.of(audience))
                .claim("customer_id", 42L).build();
    }
}
