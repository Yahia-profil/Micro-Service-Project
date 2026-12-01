package com.ticketflow.checkinservice.exceptions;

/**
 * The revocation list is still being rebuilt (just after a start): no ticket is admitted yet, because a
 * cancelled one could get in. HTTP 503 with Retry-After; the scanner retries a few seconds later.
 */
public class RevocationsNotReadyException extends RuntimeException {
    public RevocationsNotReadyException() {
        super("The entrance is starting: cancelled bookings are still being loaded, retry in a few seconds");
    }
}
