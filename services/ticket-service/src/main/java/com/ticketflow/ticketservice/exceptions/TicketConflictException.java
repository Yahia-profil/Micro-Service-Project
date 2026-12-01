package com.ticketflow.ticketservice.exceptions;

/** Same bookingId replayed with a different event or customer: HTTP 409, the existing ticket is kept. */
public class TicketConflictException extends RuntimeException {
    public TicketConflictException(String message) {
        super(message);
    }
}
