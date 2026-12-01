package com.ticketflow.checkinservice.exceptions;

import com.ticketflow.checkinservice.entities.CheckIn;

/** A genuine ticket that already went through the entrance: HTTP 409, with when and where. */
public class AlreadyCheckedInException extends RuntimeException {

    private final CheckIn first;

    public AlreadyCheckedInException(CheckIn first) {
        super("Ticket " + first.getTicketCode() + " was already checked in");
        this.first = first;
    }

    public CheckIn getFirst() {
        return first;
    }
}
