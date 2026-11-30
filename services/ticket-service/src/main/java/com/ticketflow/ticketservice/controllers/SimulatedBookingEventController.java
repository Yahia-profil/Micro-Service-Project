package com.ticketflow.ticketservice.controllers;

import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.events.BookingConfirmedEvent;
import com.ticketflow.ticketservice.service.TicketIssuer;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Simulates the delivery of a {@code ticketflow.booking.confirmed} message (same envelope JSON) without a
 * broker or booking-service. Exists ONLY with the "local" profile, and outside /api/** so the Gateway
 * never exposes it. Calls the same {@link TicketIssuer#issue} method as the Kafka listener.
 * <p>
 * 201 = ticket created, 200 = replay of the same message (existing ticket), 409 = same bookingId with
 * another event/customer, 400 = invalid message.
 */
@RestController
@Profile("local")
public class SimulatedBookingEventController {

    private final TicketIssuer issuer;

    public SimulatedBookingEventController(TicketIssuer issuer) {
        this.issuer = issuer;
    }

    @PostMapping("/dev/booking-confirmed")
    ResponseEntity<TicketResponse> bookingConfirmed(@Valid @RequestBody BookingConfirmedEvent event) {
        TicketIssuer.IssueResult result = issuer.issue(event);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(TicketResponse.from(result.ticket()));
    }
}
