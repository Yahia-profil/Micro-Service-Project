package com.ticketflow.aiassistantservice.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "event-service", url = "${assistant.services.event-base-url:}")
public interface CatalogueClient {
    @GetMapping("/api/events")
    String events(@RequestParam("page") int page, @RequestParam("size") int size);
}
