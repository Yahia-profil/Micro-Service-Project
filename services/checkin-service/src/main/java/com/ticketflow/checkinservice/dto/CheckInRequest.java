package com.ticketflow.checkinservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * What a scanner sends. Only {@code qrPayload} is required (team guide: {@code {"qrPayload": "..."}}).
 * Optional additions: {@code eventId}, the event this gate admits to (a genuine ticket for another event
 * is then refused), and {@code gate}, which gate scanned it.
 */
public record CheckInRequest(
        @NotBlank @Size(max = 512) String qrPayload,
        @Positive Long eventId,
        @Size(max = 40) String gate) {
}
