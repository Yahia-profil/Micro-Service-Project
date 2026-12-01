package com.ticketflow.ticketservice.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.events.BookingCancelledEvent;
import com.ticketflow.ticketservice.events.BookingConfirmedEvent;
import com.ticketflow.ticketservice.exceptions.BookingCancelledException;
import com.ticketflow.ticketservice.repos.TicketRepo;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * The confirmation and the cancellation of a booking come from two topics, so they can be processed
 * at the same moment. Whatever the interleaving, a cancelled booking never keeps a usable ticket.
 */
@SpringBootTest
class CancellationRaceTest {

    private static final int ROUNDS = 40;

    @Autowired
    TicketIssuer issuer;

    @Autowired
    TicketRevoker revoker;

    @Autowired
    TicketRepo tickets;

    @Test
    void aBookingCancelledWhileItsTicketIsIssuedNeverKeepsAValidTicket() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (long bookingId = 5_000; bookingId < 5_000 + ROUNDS; bookingId++) {
                CountDownLatch start = new CountDownLatch(1);
                BookingConfirmedEvent confirmed = BookingConfirmedEvent.of(bookingId, 7L, 42L);
                Future<?> issue = pool.submit(() -> {
                    start.await();
                    try {
                        return issuer.issue(confirmed);
                    } catch (BookingCancelledException tooLate) {
                        return null; // cancellation seen first: no ticket, as expected
                    }
                });
                Future<?> cancel = pool.submit(() -> {
                    start.await();
                    return revoker.cancel(BookingCancelledEvent.of(confirmed.bookingId()));
                });
                start.countDown();
                issue.get();
                cancel.get();

                Optional<Ticket> ticket = tickets.findByBookingId(bookingId);
                assertThat(ticket.isEmpty() || ticket.get().isRevoked())
                        .as("booking %d: no ticket, or a revoked one", bookingId).isTrue();
            }
        } finally {
            pool.shutdown();
        }
    }
}
