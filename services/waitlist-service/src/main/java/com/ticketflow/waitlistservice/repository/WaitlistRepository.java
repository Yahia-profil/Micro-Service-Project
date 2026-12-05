package com.ticketflow.waitlistservice.repository;

import com.ticketflow.waitlistservice.entity.WaitlistEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

import com.ticketflow.waitlistservice.enums.WaitlistStatus;
import java.time.Instant;

public interface WaitlistRepository extends JpaRepository<WaitlistEntry, Long> {

    Optional<WaitlistEntry> findByEventIdAndCustomerId(Long eventId, Long customerId);

    List<WaitlistEntry> findByEventIdOrderByPositionAscIdAsc(Long eventId);

    Optional<WaitlistEntry> findFirstByEventIdOrderByPositionDesc(Long eventId);

    Optional<WaitlistEntry> findFirstByEventIdAndStatusOrderByPositionAscIdAsc(
            Long eventId, WaitlistStatus status
    );

    List<WaitlistEntry> findByStatusAndOfferExpiresAtLessThanEqualOrderByOfferExpiresAtAscIdAsc(
            WaitlistStatus status, Instant deadline
    );
}