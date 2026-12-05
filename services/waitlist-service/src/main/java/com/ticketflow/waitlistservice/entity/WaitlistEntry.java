package com.ticketflow.waitlistservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import com.ticketflow.waitlistservice.enums.WaitlistStatus;

import java.time.Instant;

@Entity
@Table(
        name = "waitlist_entries",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_waitlist_event_customer",
                columnNames = {"event_id", "customer_id"}
        )
)
public class WaitlistEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "queue_position", nullable = false)
    private long position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WaitlistStatus status;

    private Instant offerExpiresAt;

    protected WaitlistEntry() {
        // Required by JPA.
    }

    public WaitlistEntry(Long eventId, Long customerId, long position) {
        this.eventId = eventId;
        this.customerId = customerId;
        this.position = position;
        this.status = WaitlistStatus.WAITING;
    }

    public Long getId() {
        return id;
    }

    public Long getEventId() {
        return eventId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public long getPosition() {
        return position;
    }

    public WaitlistStatus getStatus() {
        return status;
    }

    public Instant getOfferExpiresAt() {
        return offerExpiresAt;
    }

    public void offer(Instant expiresAt) {
        if (status != WaitlistStatus.WAITING) {
            throw new IllegalStateException("Only waiting entries can receive an offer");
        }
        if (expiresAt == null) {
            throw new IllegalArgumentException("An offer expiry time is required");
        }

        status = WaitlistStatus.OFFERED;
        offerExpiresAt = expiresAt;
    }

    public boolean expireIfDue(Instant now) {
        if (status != WaitlistStatus.OFFERED || now.isBefore(offerExpiresAt)) {
            return false;
        }

        status = WaitlistStatus.EXPIRED;
        return true;
    }

    public void convertIfOffered(Instant confirmedAt) {
        if (status == WaitlistStatus.OFFERED && confirmedAt.isBefore(offerExpiresAt)) {
            status = WaitlistStatus.CONVERTED;
        }
    }
}
