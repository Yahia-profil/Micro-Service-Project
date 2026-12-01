package com.ticketflow.paymentservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.json.JsonMapper;

class PaymentPublisherTest {
    @ParameterizedTest
    @EnumSource(Payment.Outcome.class)
    @SuppressWarnings("unchecked")
    void retriesWithSameEventIdAndMarksOnlyAfterBrokerAcknowledgement(Payment.Outcome outcome) {
        PaymentRepository payments = mock(PaymentRepository.class);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        JsonMapper json = JsonMapper.builder().build();
        var publisher = new PaymentPublisher(payments, kafka, json);
        var payment = new Payment(12L, 13L, new BigDecimal("50.00"), "key", outcome);
        payment.id = 9L;
        when(payments.findTop50ByPublishedFalseOrderByIdAsc()).thenReturn(List.of(payment));
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker unavailable")),
                        CompletableFuture.<SendResult<String, String>>completedFuture(null));

        publisher.publish();
        assertThat(payment.published).isFalse();
        verify(payments, never()).save(any());
        publisher.publish();
        assertThat(payment.published).isTrue();
        verify(payments).save(payment);

        var messages = ArgumentCaptor.forClass(String.class);
        String topic = outcome == Payment.Outcome.APPROVED
                ? "ticketflow.payment.succeeded" : "ticketflow.payment.failed";
        verify(kafka, times(2)).send(eq(topic), eq("12"), messages.capture());
        assertThat(messages.getAllValues().getFirst()).isEqualTo(messages.getAllValues().getLast());
        var event = json.readTree(messages.getValue());
        assertThat(event.path("eventId").asString()).isEqualTo(payment.eventId.toString());
        assertThat(event.path("eventVersion").asInt()).isEqualTo(1);
        assertThat(event.path("payload").path("status").asString()).isEqualTo(outcome.name());
    }
}
