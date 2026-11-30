package com.ticketflow.checkinservice.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * A ticket that went through the entrance. The unique constraint on ticket_code is the source of
 * truth for "a ticket admits only once", including when two gates scan the same ticket at once.
 */
@Entity
@Table(name = "checkins", uniqueConstraints =
        @UniqueConstraint(name = "uk_checkins_ticket_code", columnNames = "ticket_code"))
public class CheckIn {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_code", nullable = false, length = 20)
    private String ticketCode;

    @Column(nullable = false)
    private Long bookingId;

    @Column(nullable = false)
    private Long eventId;

    @Column(length = 40)
    private String gate;

    @Column(nullable = false, updatable = false)
    private Instant checkedInAt;

    protected CheckIn() { // required by JPA
    }

    public CheckIn(String ticketCode, Long bookingId, Long eventId, String gate, Instant checkedInAt) {
        this.ticketCode = ticketCode;
        this.bookingId = bookingId;
        this.eventId = eventId;
        this.gate = gate;
        this.checkedInAt = checkedInAt;
    }

    public Long getId() { return id; }
    public String getTicketCode() { return ticketCode; }
    public Long getBookingId() { return bookingId; }
    public Long getEventId() { return eventId; }
    public String getGate() { return gate; }
    public Instant getCheckedInAt() { return checkedInAt; }
}
