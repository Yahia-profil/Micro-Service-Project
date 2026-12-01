package com.ticketflow.ticketservice.controllers;

import com.ticketflow.ticketservice.dto.TicketResponse;
import com.ticketflow.ticketservice.service.TicketQueryService;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile({"local", "secured"})
@RequestMapping("/api/tickets")
public class TicketController {

    private final TicketQueryService service;
    private final Optional<AdmissionAccess> access;

    public TicketController(TicketQueryService service, Optional<AdmissionAccess> access) {
        this.service = service;
        this.access = access;
    }

    @GetMapping("/{bookingId}")
    TicketResponse byBooking(@PathVariable Long bookingId,
                             @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Long owner = access.map(security -> security.customerId(authorization)).orElse(null);
        return verifyOwner(TicketResponse.from(service.byBookingId(bookingId)), owner);
    }

    @GetMapping("/code/{code}")
    TicketResponse byCode(@PathVariable String code,
                          @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        Long owner = access.map(security -> security.customerId(authorization)).orElse(null);
        return verifyOwner(TicketResponse.from(service.byCode(code)), owner);
    }

    private static TicketResponse verifyOwner(TicketResponse ticket, Long owner) {
        if (owner != null && !owner.equals(ticket.customerId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket not found");
        }
        return ticket;
    }
}
