package com.ticketflow.ticketservice.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ticketflow.ticketservice.entities.Ticket;
import com.ticketflow.ticketservice.events.BookingConfirmedEvent;
import com.ticketflow.ticketservice.repos.BookingCancellationRepo;
import com.ticketflow.ticketservice.repos.TicketRepo;
import com.ticketflow.ticketservice.service.TicketIssuer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Broker down, then back: the ticket is committed with its message, the message waits in the outbox and
 * is retried with the SAME eventId until Kafka acknowledges it, then never sent again.
 */
@SpringBootTest
class OutboxRelayTest {

    @Autowired
    TicketIssuer issuer;

    @Autowired
    OutboxRelay relay;

    @Autowired
    OutboxRepo outbox;

    @Autowired
    TicketRepo tickets;

    @Autowired
    BookingCancellationRepo cancellations;

    @MockitoBean
    EventSender sender;

    /** What the broker actually received (acknowledged sends only). */
    private final List<UUID> acknowledged = new ArrayList<>();

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        cancellations.deleteAll();
        tickets.deleteAll();
        acknowledged.clear();
    }

    private void brokerDown() {
        doThrow(new TimeoutException("Topic ticketflow.ticket.issued not present in metadata after 5000 ms"))
                .when(sender).send(any());
    }

    private void brokerUp() {
        doAnswer(call -> acknowledged.add(call.<OutboxEvent>getArgument(0).getEventId())).when(sender).send(any());
    }

    @Test
    void aMessageLostByTheBrokerIsRetriedWithTheSameEventIdUntilAcknowledged() {
        brokerDown();
        BookingConfirmedEvent confirmed = BookingConfirmedEvent.of(700L, 7L, 42L);

        Ticket ticket = issuer.issue(confirmed).ticket();

        // The broker failure does not undo the ticket: both are committed, the message waits.
        assertThat(tickets.findByBookingId(700L)).isPresent();
        assertThat(relay.publishPending()).isZero();
        assertThat(relay.publishPending()).isZero();
        OutboxEvent pending = outbox.findAll().getFirst();
        assertThat(pending.getPublishedAt()).isNull();
        assertThat(pending.getAttempts()).isEqualTo(2);
        assertThat(pending.getLastError()).contains("TimeoutException");

        // A redelivered confirmation finds the ticket and adds nothing: the pending message is enough.
        issuer.issue(confirmed);
        assertThat(outbox.count()).isEqualTo(1);

        brokerUp();
        assertThat(relay.publishPending()).isEqualTo(1);
        assertThat(relay.publishPending()).isZero(); // published once, never again

        ArgumentCaptor<OutboxEvent> sent = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(sender, times(3)).send(sent.capture());
        assertThat(sent.getAllValues()).extracting(OutboxEvent::getEventId).containsOnly(pending.getEventId());
        assertThat(sent.getAllValues()).extracting(OutboxEvent::getPayload).containsOnly(pending.getPayload());
        assertThat(acknowledged).containsExactly(pending.getEventId());
        assertThat(pending.getPayload()).contains(ticket.getCode());

        OutboxEvent published = outbox.findById(pending.getId()).orElseThrow();
        assertThat(published.getPublishedAt()).isNotNull();
        assertThat(published.getAttempts()).isEqualTo(3);
        assertThat(published.getLastError()).isNull();
    }

    @Test
    void aFailedMessageIsNotOvertakenByALaterOne() {
        brokerDown();
        issuer.issue(BookingConfirmedEvent.of(701L, 7L, 42L));
        issuer.issue(BookingConfirmedEvent.of(702L, 7L, 43L));

        relay.publishPending();
        verify(sender, times(1)).send(any()); // stopped at the first failure

        brokerUp();
        assertThat(relay.publishPending()).isEqualTo(2);
        List<OutboxEvent> inOrder = outbox.findAll().stream()
                .sorted((a, b) -> Long.compare(a.getId(), b.getId())).toList();
        assertThat(acknowledged).containsExactly(inOrder.get(0).getEventId(), inOrder.get(1).getEventId());
        assertThat(outbox.countByPublishedAtIsNull()).isZero();
    }
}
