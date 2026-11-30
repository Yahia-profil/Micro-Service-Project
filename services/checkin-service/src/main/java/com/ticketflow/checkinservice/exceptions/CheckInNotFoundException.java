package com.ticketflow.checkinservice.exceptions;

/** This ticket has not been checked in (or does not exist): HTTP 404. */
public class CheckInNotFoundException extends RuntimeException {
    public CheckInNotFoundException(String message) {
        super(message);
    }
}
