package com.ticketflow.waitlistservice.dto;

import com.ticketflow.waitlistservice.entity.WaitlistEntry;
import com.ticketflow.waitlistservice.enums.WaitlistStatus;

import java.time.Instant;

public record WaitlistResponse(
        Long id,
        Long eventId,
        Long customerId,
        long position,
        WaitlistStatus status,
        Instant offerExpiresAt
) {
    public static WaitlistResponse from(WaitlistEntry entry) {
        return new WaitlistResponse(
                entry.getId(),
                entry.getEventId(),
                entry.getCustomerId(),
                entry.getPosition(),
                entry.getStatus(),
                entry.getOfferExpiresAt()
        );
    }
}