package com.ticketflow.aiassistantservice.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Collections;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record EventPageResponse(
        List<EventSummary> content,
        int number,
        int size,
        long totalElements,
        int totalPages,
        boolean last
) {
    public EventPageResponse {
        content = content == null ? Collections.emptyList() : List.copyOf(content);
    }
}