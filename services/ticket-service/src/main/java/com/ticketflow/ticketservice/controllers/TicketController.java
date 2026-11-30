package com.ticketflow.ticketservice.controllers;

import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.service.TicketQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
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
