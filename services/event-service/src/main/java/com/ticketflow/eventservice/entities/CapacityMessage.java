package com.ticketflow.eventservice.entities;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
public class CapacityMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID messageId = UUID.randomUUID();
    private Long eventId;
    private int quantity;
    private boolean soldOut;
    private Instant occurredAt = Instant.now();

    protected CapacityMessage() {}

    public CapacityMessage(Long eventId, int quantity, boolean soldOut) {
        this.eventId = eventId;
        this.quantity = quantity;
        this.soldOut = soldOut;
    }

    public Long getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public Long getEventId() { return eventId; }
    public int getQuantity() { return quantity; }
    public boolean isSoldOut() { return soldOut; }
    public Instant getOccurredAt() { return occurredAt; }
}
