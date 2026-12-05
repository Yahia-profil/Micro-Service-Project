package com.ticketflow.eventservice.service;

import com.ticketflow.eventservice.entities.Event;
import com.ticketflow.eventservice.entities.CapacityMessage;
import com.ticketflow.eventservice.repos.CapacityOutbox;
import com.ticketflow.eventservice.entities.SeatHold;
import com.ticketflow.eventservice.exceptions.CapacityUnavailableException;
import com.ticketflow.eventservice.exceptions.EventNotFoundException;
import com.ticketflow.eventservice.exceptions.InvalidEventStateException;
import com.ticketflow.eventservice.repos.EventRepo;
import com.ticketflow.eventservice.repos.SeatHoldRepo;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SeatHoldService {
    private final EventRepo events;
    private final SeatHoldRepo holds;

    private final CapacityOutbox outbox;

    public SeatHoldService(EventRepo events, SeatHoldRepo holds, CapacityOutbox outbox) {
        this.events = events;
        this.holds = holds;
        this.outbox = outbox;
    }

    public void reserve(Long eventId, UUID holdId, int quantity, Instant expiresAt, BigDecimal unitPrice) {
        Event event = lock(eventId);
        SeatHold existing = find(eventId, holdId);
        if (existing != null) {
            if (existing.getQuantity() != quantity || existing.getState() == SeatHold.State.RELEASED
                    || !existing.getExpiresAt().isAfter(Instant.now())) {
                throw new InvalidEventStateException("Seat hold is expired, released or conflicts with this request");
            }
            return;
        }
        if (!event.isBookable() || !expiresAt.isAfter(Instant.now())
                || event.getTicketPrice().compareTo(unitPrice) != 0) {
            throw new InvalidEventStateException("Event is closed, the deadline passed or the catalogue price changed");
        }
        if (event.availableCapacity() < quantity) {
            throw new CapacityUnavailableException(eventId, quantity);
        }
        event.adjustManagedSeats(quantity);
        holds.save(new SeatHold(holdId, eventId, quantity, expiresAt));
        if (event.availableCapacity() == 0) {
            event.markSoldOut();
            outbox.save(new CapacityMessage(eventId, 0, true));
        }
    }

    public void pin(Long eventId, UUID holdId) {
        lock(eventId);
        SeatHold hold = find(eventId, holdId);
        if (hold == null || hold.getState() == SeatHold.State.RELEASED
                || !hold.getExpiresAt().isAfter(Instant.now())) {
            throw new InvalidEventStateException("Seat hold is no longer payable");
        }
        hold.pin();
    }

    public void release(Long eventId, UUID holdId) {
        Event event = lock(eventId);
        release(event, find(eventId, holdId));
    }

    public void expire(Long eventId, UUID holdId, Instant cutoff) {
        Event event = lock(eventId);
        SeatHold hold = find(eventId, holdId);
        if (hold != null && hold.getState() == SeatHold.State.HELD && !hold.getExpiresAt().isAfter(cutoff)) {
            release(event, hold);
        }
    }

    private void release(Event event, SeatHold hold) {
        if (hold != null && hold.getState() != SeatHold.State.RELEASED) {
            boolean soldOut = event.hasSoldOut();
            event.adjustManagedSeats(-hold.getQuantity());
            hold.release();
            if (event.isBookable() && soldOut) {
                event.markSoldOut();
                outbox.save(new CapacityMessage(event.getId(), hold.getQuantity(), false));
            }
        }
    }

    private SeatHold find(Long eventId, UUID holdId) {
        SeatHold hold = holds.findById(holdId).orElse(null);
        if (hold != null && !hold.getEventId().equals(eventId)) {
            throw new InvalidEventStateException("Seat hold belongs to another event");
        }
        return hold;
    }

    private Event lock(Long eventId) {
        return events.findLockedById(eventId).orElseThrow(() -> new EventNotFoundException(eventId));
    }
}
