package com.ticketflow.checkinservice.exceptions;

/**
 * The revocation list cannot be confirmed up to date (just after a start, or Kafka unreachable): no ticket
 * is admitted, because a cancelled one could get in. HTTP 503 with Retry-After; the scanner retries later.
 */
public class RevocationsNotReadyException extends RuntimeException {
    public RevocationsNotReadyException() {
        super("Cancelled bookings cannot be confirmed up to date yet (starting or Kafka unreachable), retry in a few seconds");
    }
}
