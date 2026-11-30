package com.ticketflow.bookingservice.clients;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Internal HTTP client for event-service. The name matches the remote
 * {@code spring.application.name}, so Eureka and Spring Cloud LoadBalancer resolve it.
 * {@code ticketflow.clients.event-service.url} is empty by default: set
 * {@code EVENT_SERVICE_URL} only to bypass Eureka while working on a single service.
 */
@FeignClient(name = "event-service", url = "${ticketflow.clients.event-service.url:}")
public interface EventClient {

    @GetMapping("/api/events/{id}")
    EventResponse getById(@PathVariable("id") Long id);

    record Hold(int quantity, Instant expiresAt, BigDecimal unitPrice) {}

    @PutMapping("/internal/events/{eventId}/holds/{holdId}")
    void reserveHold(@PathVariable("eventId") Long eventId, @PathVariable("holdId") UUID holdId,
                     @RequestBody Hold request);

    @PutMapping("/internal/events/{eventId}/holds/{holdId}/pin")
    void pinHold(@PathVariable("eventId") Long eventId, @PathVariable("holdId") UUID holdId);

    @DeleteMapping("/internal/events/{eventId}/holds/{holdId}")
    void releaseHold(@PathVariable("eventId") Long eventId, @PathVariable("holdId") UUID holdId);
}
