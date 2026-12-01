package com.ticketflow.aiassistantservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record EventSummary(
        Long id,
        String title,
        String city,
        Integer availableCapacity
) {
}
