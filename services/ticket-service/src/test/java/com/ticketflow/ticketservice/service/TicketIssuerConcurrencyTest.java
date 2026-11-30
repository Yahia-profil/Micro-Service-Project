package com.ticketflow.ticketservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ticketflow.ticketservice.events.BookingConfirmedEvent;
import com.ticketflow.ticketservice.events.TicketEventPublisher;
import com.ticketflow.ticketservice.repos.TicketRepo;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Kafka may deliver the same message twice at the same time: still exactly one ticket. */
@SpringBootTest
class TicketIssuerConcurrencyTest {

    private static final int DELIVERIES = 10;

    @Autowired
    TicketIssuer issuer;

    @Autowired
    TicketRepo tickets;

    @MockitoBean
    TicketEventPublisher publisher;

    @Test
    void concurrentDeliveriesOfTheSameMessageIssueOneTicket() throws Exception {
        BookingConfirmedEvent event = BookingConfirmedEvent.of(900L, 7L, 42L);
        ExecutorService pool = Executors.newFixedThreadPool(DELIVERIES);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<TicketIssuer.IssueResult>> results = new ArrayList<>();
        for (int i = 0; i < DELIVERIES; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return issuer.issue(event);
            }));
        }
        start.countDown();

        int created = 0;
        String code = null;
        for (Future<TicketIssuer.IssueResult> result : results) {
            TicketIssuer.IssueResult r = result.get();
            created += r.created() ? 1 : 0;
            code = code == null ? r.ticket().getCode() : code;
            assertThat(r.ticket().getCode()).isEqualTo(code); // everybody sees the same ticket
        }
        pool.shutdown();

        assertThat(created).isEqualTo(1);
        assertThat(tickets.findAll()).filteredOn(t -> t.getBookingId().equals(900L)).hasSize(1);
        verify(publisher, times(1)).ticketIssued(any());
    }
}
