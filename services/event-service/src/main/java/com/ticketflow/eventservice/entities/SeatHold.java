package com.ticketflow.eventservice.entities;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
public class SeatHold {
    public enum State { HELD, PINNED, RELEASED }

    @Id
    private UUID id;
    private Long eventId;
    private int quantity;
    private Instant expiresAt;
    @Enumerated(EnumType.STRING)
    private State state;

    protected SeatHold() {}

    public SeatHold(UUID id, Long eventId, int quantity, Instant expiresAt) {
        this.id = id;
        this.eventId = eventId;
        this.quantity = quantity;
        this.expiresAt = expiresAt;
        this.state = State.HELD;
    }

    public UUID getId() { return id; }
    public Long getEventId() { return eventId; }
    public int getQuantity() { return quantity; }
    public Instant getExpiresAt() { return expiresAt; }
    public State getState() { return state; }
    public void pin() { state = State.PINNED; }
    public void release() { state = State.RELEASED; }
}
