package com.ticketflow.waitlistservice.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "active_waitlists")
public class ActiveWaitlist {

    @Id
    private Long eventId;

    protected ActiveWaitlist() {
        // Required by JPA.
    }

    public ActiveWaitlist(Long eventId) {
        this.eventId = eventId;
    }
}