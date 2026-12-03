package com.ticketflow.aiassistantservice.client;

import com.ticketflow.aiassistantservice.dto.BookingSummary;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "booking-service", url = "${assistant.services.booking-base-url:}")
public interface BookingLookupClient {
    @GetMapping("/api/bookings/{id}")
    BookingSummary byId(@PathVariable("id") long id);
}
