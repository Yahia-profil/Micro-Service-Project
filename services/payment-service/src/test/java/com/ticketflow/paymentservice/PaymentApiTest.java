package com.ticketflow.paymentservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.concurrent.CompletableFuture;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentApiTest {
    @Autowired MockMvc mvc;
    @Autowired PaymentRepository payments;

    @ParameterizedTest
    @EnumSource(Payment.Outcome.class)
    void createsEachOutcomeAndReplaysIt(Payment.Outcome outcome) throws Exception {
        String key = UUID.randomUUID().toString();
        submit(key, "95.50", outcome.name()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(outcome.name()));
        Payment payment = payments.findByIdempotencyKey(key).orElseThrow();
        submit(key, "95.5", outcome.name()).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(payment.id))
                .andExpect(jsonPath("$.providerRef").value(payment.providerRef()));
        submit(key, "96", outcome.name()).andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(get("/api/payments/{id}", payment.id)).andExpect(status().isOk());
        mvc.perform(get("/api/payments").param("bookingId", "12")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(payment.id));
    }

    @Test
    void closingAnAttemptReturnsTheResultOrBlocksACommandThatArrivesLate() throws Exception {
        String paidKey = UUID.randomUUID().toString();
        submit(paidKey, "100", "APPROVED").andExpect(status().isCreated());
        close(paidKey).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

        String closedKey = UUID.randomUUID().toString();
        close(closedKey).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UNAVAILABLE"));
        close(closedKey).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UNAVAILABLE"));
        submit(closedKey, "100", "APPROVED").andExpect(status().isConflict());
        Payment closed = payments.findByIdempotencyKey(closedKey).orElseThrow();
        assertThat(closed.published).isTrue();
        mvc.perform(get("/api/payments/{id}", closed.id)).andExpect(status().isNotFound());
    }

    private ResultActions close(String key) throws Exception {
        return mvc.perform(put("/internal/payments/close-attempt").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"bookingId":12,"customerId":99,"amount":100,"idempotencyKey":"%s"}
                        """.formatted(key)));
    }

    @Test
    void validatesInputAndMissingPayments() throws Exception {
        submit("invalid-amount", "0", "APPROVED").andExpect(status().isBadRequest());
        submit("invalid-outcome", "100", "UNKNOWN").andExpect(status().isBadRequest());
        mvc.perform(get("/api/payments/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/payments").param("bookingId", "0")).andExpect(status().isBadRequest());
    }

    @Test
    void concurrentRequestsCreateExactlyOnePayment() {
        String key = UUID.randomUUID().toString();
        var first = CompletableFuture.supplyAsync(() -> submitStatus(key));
        var second = CompletableFuture.supplyAsync(() -> submitStatus(key));
        assertThat(new int[] {first.join(), second.join()}).containsExactlyInAnyOrder(200, 201);
    }

    private int submitStatus(String key) {
        try {
            return submit(key, "100", "APPROVED").andReturn().getResponse().getStatus();
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private ResultActions submit(String key, String amount, String outcome) throws Exception {
        return mvc.perform(post("/api/payments").contentType(MediaType.APPLICATION_JSON).content("""
                {"bookingId":12,"customerId":99,"amount":%s,"idempotencyKey":"%s","forceOutcome":"%s"}
                """.formatted(amount, key, outcome)));
    }
}
