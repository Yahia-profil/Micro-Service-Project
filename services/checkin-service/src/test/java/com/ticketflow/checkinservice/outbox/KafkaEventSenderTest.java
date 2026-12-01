package com.ticketflow.checkinservice.outbox;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.common.errors.NotEnoughReplicasException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

/** The Kafka sender returns only on the broker's acknowledgement; anything else is a failure to retry. */
class KafkaEventSenderTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);

    private final KafkaEventSender sender = new KafkaEventSender(kafka, 100);

    private final OutboxEvent event = new OutboxEvent(UUID.randomUUID(), "ticketflow.ticket.checked-in", "42",
            "TicketCheckedIn", "{\"eventType\":\"TicketCheckedIn\"}", Instant.now());

    @Test
    void anAcknowledgedMessageIsSentWithItsKeyAndStoredJson() {
        when(kafka.send("ticketflow.ticket.checked-in", "42", event.getPayload()))
                .thenReturn(CompletableFuture.completedFuture(null));

        assertThatCode(() -> sender.send(event)).doesNotThrowAnyException();
        verify(kafka).send("ticketflow.ticket.checked-in", "42", event.getPayload());
    }

    @Test
    void aRejectedMessageIsAFailure() {
        when(kafka.send("ticketflow.ticket.checked-in", "42", event.getPayload()))
                .thenReturn(CompletableFuture.failedFuture(new NotEnoughReplicasException("not enough replicas")));

        assertThatThrownBy(() -> sender.send(event))
                .isInstanceOf(EventSendException.class)
                .hasCauseInstanceOf(NotEnoughReplicasException.class);
    }

    @Test
    void aMessageWithoutAcknowledgementInTimeIsAFailure() {
        when(kafka.send("ticketflow.ticket.checked-in", "42", event.getPayload()))
                .thenReturn(new CompletableFuture<SendResult<String, String>>()); // never acknowledged

        assertThatThrownBy(() -> sender.send(event))
                .isInstanceOf(EventSendException.class)
                .hasCauseInstanceOf(java.util.concurrent.TimeoutException.class);
    }
}
