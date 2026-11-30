package com.ticketflow.eventservice.repos;

import com.ticketflow.eventservice.entities.SeatHold;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SeatHoldRepo extends JpaRepository<SeatHold, UUID> {
    List<SeatHold> findTop50ByStateAndExpiresAtBeforeOrderByExpiresAt(
            SeatHold.State state, Instant cutoff);
}
