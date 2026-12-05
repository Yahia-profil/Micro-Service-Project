package com.ticketflow.waitlistservice.service;

import com.ticketflow.waitlistservice.entity.WaitlistEntry;

import java.util.List;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;


public interface WaitlistService {

    WaitlistEntry join(Long eventId, Long customerId);

    List<WaitlistEntry> findByEventId(Long eventId);

    boolean withdraw(Long id);

    Optional<WaitlistEntry> offerNext(Long eventId, Instant now, Duration offerDuration);

    List<WaitlistEntry> expireDueOffers(Instant now, Duration offerDuration);

    Optional<WaitlistEntry> handleSeatReleased(UUID messageId, Long eventId, Instant now);

    void activate(Long eventId);
    void bookingConfirmed(Long eventId, Long customerId, Instant confirmedAt);
}
