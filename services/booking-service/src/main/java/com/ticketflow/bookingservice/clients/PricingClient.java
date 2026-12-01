package com.ticketflow.bookingservice.clients;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "pricing-service", url = "${ticketflow.clients.pricing-service.url:}")
public interface PricingClient {
    @PostMapping("/internal/pricing/promos/redeem")
    Redemption redeem(@RequestHeader("X-Pricing-Token") String token, @RequestBody Command command);

    record Command(String idempotencyKey, String bookingId, String promoCode, BigDecimal unitPrice, int quantity) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Redemption(boolean promoApplied, BigDecimal total) {}
}
