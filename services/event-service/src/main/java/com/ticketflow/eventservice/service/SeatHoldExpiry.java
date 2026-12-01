package com.ticketflow.eventservice.service;

import com.ticketflow.eventservice.entities.SeatHold;
import com.ticketflow.eventservice.repos.SeatHoldRepo;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class SeatHoldExpiry {
    private final SeatHoldRepo holds;
    private final SeatHoldService service;

    SeatHoldExpiry(SeatHoldRepo holds, SeatHoldService service) {
        this.holds = holds;
        this.service = service;
    }

    @Scheduled(fixedDelayString = "${ticketflow.seat-hold.sweep-ms:5000}")
    void expire() {
        Instant cutoff = Instant.now();
        for (SeatHold hold : holds.findTop50ByStateAndExpiresAtBeforeOrderByExpiresAt(SeatHold.State.HELD, cutoff)) {
            service.expire(hold.getEventId(), hold.getId(), cutoff);
        }
    }
}
