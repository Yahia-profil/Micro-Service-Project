package com.ticketflow.checkinservice.signing;

/** The qrPayload is malformed, or its signature does not match its content. */
public class InvalidTicketSignatureException extends RuntimeException {
    public InvalidTicketSignatureException(String message) {
        super(message);
    }
}
