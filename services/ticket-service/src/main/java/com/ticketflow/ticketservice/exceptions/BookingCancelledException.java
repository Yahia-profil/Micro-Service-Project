package com.ticketflow.ticketservice.exceptions;

/** The booking was cancelled before its ticket was issued: no ticket, HTTP 409 on the simulation. */
public class BookingCancelledException extends RuntimeException {
    public BookingCancelledException(Long bookingId) {
        super("Booking " + bookingId + " was cancelled: no ticket is issued");
    }
}
