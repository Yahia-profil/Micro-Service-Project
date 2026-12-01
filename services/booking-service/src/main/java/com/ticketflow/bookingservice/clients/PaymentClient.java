package com.ticketflow.bookingservice.clients;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.ticketflow.bookingservice.entities.PaymentOutcome;
import java.math.BigDecimal;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "payment-service", url = "${ticketflow.clients.payment-service.url:}")
public interface PaymentClient {
    @PostMapping("/api/payments")
    Result create(@RequestBody Command command);

    @PutMapping("/internal/payments/close-attempt")
    Result closeAttempt(@RequestBody Command command);

    record Command(Long bookingId, Long customerId, BigDecimal amount, String idempotencyKey,
                   PaymentOutcome forceOutcome) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Result(PaymentOutcome status) {}
}
