package com.ticketflow.ticketservice.controllers;

import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.service.TicketQueryService;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * LOCAL DEMO ONLY ("local" profile). These routes return a usable qrPayload to whoever asks, without
 * checking that the caller owns the ticket: they must not be reachable through the Gateway until the
 * server-side ownership check exists (activation conditions in the README, "Contrôle des accès").
 * Without the profile the controller does not exist and the paths answer 404.
 */
@RestController
@Profile("local")
@RequestMapping("/api/tickets")
public class TicketController {

    private final TicketQueryService service;

    public TicketController(TicketQueryService service) {
        this.service = service;
    }

    @GetMapping("/{bookingId}")
    TicketResponse byBooking(@PathVariable Long bookingId) {
        return TicketResponse.from(service.byBookingId(bookingId));
    }

    @GetMapping("/code/{code}")
    TicketResponse byCode(@PathVariable String code) {
        return TicketResponse.from(service.byCode(code));
    }
}
