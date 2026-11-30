package com.ticketflow.auditservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class AuditApiTest {
    @Autowired AuditConsumer consumer;
    @Autowired AuditRepository entries;
    @Autowired MockMvc mvc;

    @Test
    void deduplicatesFiltersAndLimitsTraces() throws Exception {
        UUID eventId = UUID.randomUUID();
        var payment = record("ticketflow.payment.succeeded", "12", eventId, "PaymentSucceeded",
                "2026-11-17T10:00:00Z", "{\"paymentId\":42,\"amount\":500}");
        consumer.consume(payment);
        consumer.consume(payment);
        consumer.consume(record("ticketflow.booking.confirmed", "12", UUID.randomUUID(),
                "BookingConfirmed", "2026-11-17T11:00:00Z", "{}"));
        consumer.consume(new ConsumerRecord<>("ticketflow.booking.status", 0, 0L, "12", "{}"));
        assertThat(entries.count()).isEqualTo(2);

        mvc.perform(get("/api/audit").param("entityType", "payment").param("entityId", "42"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].eventId").value(eventId.toString()))
                .andExpect(jsonPath("$[0].payload.amount").value(500));
        mvc.perform(get("/api/audit").param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("BookingConfirmed"));
        mvc.perform(get("/api/audit").param("limit", "201")).andExpect(status().isBadRequest());
    }

    private ConsumerRecord<String, String> record(String topic, String key, UUID id,
                                                   String type, String date, String payload) {
        return new ConsumerRecord<>(topic, 0, 0L, key, """
                {"eventId":"%s","eventType":"%s","eventVersion":1,"occurredAt":"%s","payload":%s}
                """.formatted(id, type, date, payload));
    }
}
