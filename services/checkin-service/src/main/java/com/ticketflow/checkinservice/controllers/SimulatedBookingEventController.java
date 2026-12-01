package com.ticketflow.checkinservice.controllers;

import com.ticketflow.checkinservice.events.BookingCancelledEvent;
import com.ticketflow.checkinservice.service.RevocationService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Simulates the delivery of a {@code ticketflow.booking.cancelled} message (same envelope JSON) without a
 * broker or booking-service. Exists ONLY with the "local" profile, outside /api/** so the Gateway never
 * exposes it. Calls the same method as the Kafka listener. 200 {bookingId, firstNotice}, 400.
 */
@RestController
@Profile("local & !secured")
public class SimulatedBookingEventController {

    private final RevocationService revocations;

    public SimulatedBookingEventController(RevocationService revocations) {
        this.revocations = revocations;
    }

    @PostMapping("/dev/booking-cancelled")
    Map<String, Object> bookingCancelled(@Valid @RequestBody BookingCancelledEvent event) {
        return Map.of("bookingId", event.bookingId(), "firstNotice", revocations.record(event));
    }
}
