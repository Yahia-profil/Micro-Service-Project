package com.ticketflow.waitlistservice.scheduler;

import com.ticketflow.waitlistservice.service.WaitlistService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public class WaitlistExpiryScheduler {

    private final WaitlistService waitlistService;
    private final Duration offerDuration;

    public WaitlistExpiryScheduler(
            WaitlistService waitlistService,
            @Value("${waitlist.offer.duration:PT5M}") Duration offerDuration
    ) {
        this.waitlistService = waitlistService;
        this.offerDuration = offerDuration;
    }

    @Scheduled(fixedDelayString = "${waitlist.offer.expiry-check-ms:5000}")
    public void expireOffers() {
        waitlistService.expireDueOffers(Instant.now(), offerDuration);
    }
}