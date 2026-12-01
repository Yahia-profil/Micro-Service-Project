package com.ticketflow.ticketservice.controllers;

import com.ticketflow.ticketservice.dto.CancellationResponse;
import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.events.BookingCancelledEvent;
import com.ticketflow.ticketservice.events.BookingConfirmedEvent;
import com.ticketflow.ticketservice.service.TicketIssuer;
import com.ticketflow.ticketservice.service.TicketRevoker;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Simulates the delivery of {@code ticketflow.booking.confirmed} and {@code ticketflow.booking.cancelled}
 * messages (same envelope JSON) without a broker or booking-service. Exists ONLY with the "local"
 * profile, and outside /api/** so the Gateway never exposes it. Calls the same methods as the Kafka
 * listeners.
 * <p>
 * booking-confirmed: 201 = ticket created, 200 = replay (existing ticket), 409 = same bookingId with
 * another event/customer, or booking already cancelled, 400 = invalid message.
 * booking-cancelled: 200 with the revoked ticket code (null when no ticket was issued yet), 400.
 */
@RestController
@Profile("local & !secured")
public class SimulatedBookingEventController {

    private final TicketIssuer issuer;
    private final TicketRevoker revoker;

    public SimulatedBookingEventController(TicketIssuer issuer, TicketRevoker revoker) {
        this.issuer = issuer;
        this.revoker = revoker;
    }

    @PostMapping("/dev/booking-confirmed")
    ResponseEntity<TicketResponse> bookingConfirmed(@Valid @RequestBody BookingConfirmedEvent event) {
        TicketIssuer.IssueResult result = issuer.issue(event);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(TicketResponse.from(result.ticket()));
    }

    @PostMapping("/dev/booking-cancelled")
    CancellationResponse bookingCancelled(@Valid @RequestBody BookingCancelledEvent event) {
        return CancellationResponse.from(revoker.cancel(event));
    }
}
