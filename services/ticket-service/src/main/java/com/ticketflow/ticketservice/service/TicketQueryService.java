package com.ticketflow.ticketservice.service;

import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.exceptions.TicketNotFoundException;
import com.ticketflow.ticketservice.repos.TicketRepo;
import org.springframework.stereotype.Service;

@Service
public class TicketQueryService {

    private final TicketRepo tickets;

    public TicketQueryService(TicketRepo tickets) {
        this.tickets = tickets;
    }

    public Ticket byBookingId(Long bookingId) {
        return tickets.findByBookingId(bookingId)
                .orElseThrow(() -> new TicketNotFoundException("No ticket for booking " + bookingId));
    }

    public Ticket byCode(String code) {
        return tickets.findByCode(code)
                .orElseThrow(() -> new TicketNotFoundException("No ticket with code " + code));
    }
}
