package com.ticketflow.checkinservice.exceptions;

import org.springframework.http.HttpStatus;

/**
 * The ticket must not open the door, with a machine-readable {@code reason} so a scanner can show the
 * right message: forged or unreadable QR (INVALID_TICKET, HTTP 400), genuine ticket whose booking was
 * cancelled (TICKET_REVOKED, HTTP 409), or genuine ticket for another event than the one the gate
 * admits to (WRONG_EVENT, HTTP 422).
 */
public class TicketRejectedException extends RuntimeException {

    public enum Reason {
        INVALID_TICKET(HttpStatus.BAD_REQUEST),
        TICKET_REVOKED(HttpStatus.CONFLICT),
        WRONG_EVENT(HttpStatus.UNPROCESSABLE_CONTENT);

        private final HttpStatus status;

        Reason(HttpStatus status) {
            this.status = status;
        }

        public HttpStatus status() {
            return status;
        }
    }

    private final Reason reason;

    public TicketRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
