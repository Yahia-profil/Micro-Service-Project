package com.ticketflow.waitlistservice.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "processed_seat_releases")
public class ProcessedSeatRelease {

    @Id
    private UUID id;
    private Long eventId;
    private boolean processed;

    protected ProcessedSeatRelease() {
        // Required by JPA.
    }

    public ProcessedSeatRelease(UUID id, Long eventId) {
        this.id = id;
        this.eventId = eventId;
    }

    public boolean isProcessed() {
        return processed;
    }

    public void markProcessed() {
        this.processed = true;
    }
}