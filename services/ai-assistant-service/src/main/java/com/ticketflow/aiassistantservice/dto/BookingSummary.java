package com.ticketflow.aiassistantservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingSummary(
        Long id,
        String status,
        Long eventId,
        Integer quantity,
        Long customerId
) {
}
