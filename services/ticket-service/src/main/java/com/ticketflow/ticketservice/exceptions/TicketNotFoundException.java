package com.ticketflow.ticketservice.exceptions;

/** No ticket for this booking or this code: HTTP 404. */
public class TicketNotFoundException extends RuntimeException {
    public TicketNotFoundException(String message) {
        super(message);
    }
}
