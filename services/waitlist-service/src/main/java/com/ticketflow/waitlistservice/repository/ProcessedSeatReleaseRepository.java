package com.ticketflow.waitlistservice.repository;

import com.ticketflow.waitlistservice.entity.ProcessedSeatRelease;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

import java.util.List;

public interface ProcessedSeatReleaseRepository
        extends JpaRepository<ProcessedSeatRelease, UUID> {

    List<ProcessedSeatRelease> findByEventIdAndProcessedFalse(Long eventId);
}