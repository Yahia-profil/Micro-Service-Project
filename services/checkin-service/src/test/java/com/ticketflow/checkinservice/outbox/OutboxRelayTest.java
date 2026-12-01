package com.ticketflow.checkinservice.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ticketflow.checkinservice.dto.CheckInRequest;
import com.ticketflow.checkinservice.exceptions.AlreadyCheckedInException;
import com.ticketflow.checkinservice.repos.CheckInRepo;
import com.ticketflow.checkinservice.service.CheckInService;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import java.time.Instant;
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
 * Broker down, then back: the entry is committed with its message, the message waits in the outbox and
 * is retried with the SAME eventId until Kafka acknowledges it, then never sent again.
 */
@SpringBootTest
class OutboxRelayTest {

    @Autowired
    CheckInService service;

    @Autowired
    OutboxRelay relay;

    @Autowired
    OutboxRepo outbox;

    @Autowired
    CheckInRepo checkIns;

    @Autowired
    TicketSigner signer;

    @MockitoBean
    EventSender sender;

    private final List<UUID> acknowledged = new ArrayList<>();

    @BeforeEach
    void clean() {
        outbox.deleteAll();
        checkIns.deleteAll();
        acknowledged.clear();
    }

    private void brokerDown() {
        doThrow(new TimeoutException("Topic ticketflow.ticket.checked-in not present in metadata after 5000 ms"))
                .when(sender).send(any());
    }

    private void brokerUp() {
        doAnswer(call -> acknowledged.add(call.<OutboxEvent>getArgument(0).getEventId())).when(sender).send(any());
    }

    @Test
    void anEntryAnnouncementLostByTheBrokerIsRetriedWithTheSameEventIdUntilAcknowledged() {
        brokerDown();
        String qr = signer.sign(new TicketPayload(600L, 7L, "TKT-OUTB-OXOX-0001", Instant.now()));

        service.admit(new CheckInRequest(qr, 7L, "A1"));

        // The broker failure does not undo the entry: the person is in, the message waits.
        assertThat(checkIns.findByTicketCode("TKT-OUTB-OXOX-0001")).isPresent();
        assertThat(relay.publishPending()).isZero();
        assertThat(relay.publishPending()).isZero();
        OutboxEvent pending = outbox.findAll().getFirst();
        assertThat(pending.getPublishedAt()).isNull();
        assertThat(pending.getAttempts()).isEqualTo(2);
        assertThat(pending.getLastError()).contains("TimeoutException");

        // A second scan is refused and adds no message: the pending one is enough.
        assertThatThrownBy(() -> service.admit(new CheckInRequest(qr, 7L, "B2")))
                .isInstanceOf(AlreadyCheckedInException.class);
        assertThat(outbox.count()).isEqualTo(1);

        brokerUp();
        assertThat(relay.publishPending()).isEqualTo(1);
        assertThat(relay.publishPending()).isZero();

        ArgumentCaptor<OutboxEvent> sent = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(sender, times(3)).send(sent.capture());
        assertThat(sent.getAllValues()).extracting(OutboxEvent::getEventId).containsOnly(pending.getEventId());
        assertThat(sent.getAllValues()).extracting(OutboxEvent::getPayload).containsOnly(pending.getPayload());
        assertThat(acknowledged).containsExactly(pending.getEventId());

        OutboxEvent published = outbox.findById(pending.getId()).orElseThrow();
        assertThat(published.getPublishedAt()).isNotNull();
        assertThat(published.getAttempts()).isEqualTo(3);
        assertThat(published.getLastError()).isNull();
    }
}
