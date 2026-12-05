package com.ticketflow.waitlistservice.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record WaitlistJoinRequest(
        @NotNull @Positive Long eventId,
        @NotNull @Positive Long customerId
) {
}