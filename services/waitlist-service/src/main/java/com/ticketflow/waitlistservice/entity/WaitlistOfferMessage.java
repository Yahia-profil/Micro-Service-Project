package com.ticketflow.waitlistservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "waitlist_offer_outbox")
public class WaitlistOfferMessage {

    @Id
    private UUID id;

    @Column(nullable = false)
    private Long entryId;

    @Column(nullable = false)
    private Long eventId;

    @Column(nullable = false)
    private Long customerId;

    @Column(nullable = false)
    private Instant occurredAt;

    @Column(nullable = false)
    private Instant expiresAt;

    protected WaitlistOfferMessage() {
        // Required by JPA.
    }

    public WaitlistOfferMessage(WaitlistEntry entry, Instant occurredAt) {
        this.id = UUID.randomUUID();
        this.entryId = entry.getId();
        this.eventId = entry.getEventId();
        this.customerId = entry.getCustomerId();
        this.occurredAt = occurredAt;
        this.expiresAt = entry.getOfferExpiresAt();
    }

    public UUID getId() {
        return id;
    }

    public Long getEntryId() {
        return entryId;
    }

    public Long getEventId() {
        return eventId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}