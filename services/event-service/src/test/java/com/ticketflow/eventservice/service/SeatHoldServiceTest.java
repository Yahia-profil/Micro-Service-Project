package com.ticketflow.eventservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ticketflow.eventservice.dto.EventRequest;
import com.ticketflow.eventservice.dto.SeatRequest;
import com.ticketflow.eventservice.exceptions.CapacityUnavailableException;
import com.ticketflow.eventservice.exceptions.InvalidEventStateException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class SeatHoldServiceTest {
    private static final BigDecimal PRICE = new BigDecimal("100.00");
    @Autowired EventService events;
    @Autowired SeatHoldService holds;

    @Test
    void onlyOneConcurrentHoldWinsAndReleaseIsIdempotent() throws Exception {
        Long eventId = oneSeatEvent();
        Instant deadline = Instant.now().plusSeconds(120);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> reserveAfter(start, eventId, first, deadline));
            var b = executor.submit(() -> reserveAfter(start, eventId, second, deadline));
            start.countDown();
            boolean firstWon = a.get(10, TimeUnit.SECONDS);
            assertThat(b.get(10, TimeUnit.SECONDS)).isNotEqualTo(firstWon);
            UUID winner = firstWon ? first : second;
            holds.reserve(eventId, winner, 1, deadline, PRICE);
            assertThat(events.availability(eventId).availableCapacity()).isZero();
            assertThatThrownBy(() -> events.release(eventId, new SeatRequest(1, "legacy")))
                    .isInstanceOf(IllegalArgumentException.class);
            holds.release(eventId, winner);
            holds.release(eventId, winner);
            assertThat(events.availability(eventId).availableCapacity()).isEqualTo(1);
        }
    }

    @Test
    void expiryReturnsOrphanedSeatsButPreservesPinnedSeats() {
        Long eventId = oneSeatEvent();
        Instant deadline = Instant.now().plusSeconds(120);
        UUID orphan = UUID.randomUUID();
        holds.reserve(eventId, orphan, 1, deadline, PRICE);
        holds.expire(eventId, orphan, deadline.plusMillis(1));
        assertThatThrownBy(() -> holds.pin(eventId, orphan)).isInstanceOf(InvalidEventStateException.class);

        UUID sale = UUID.randomUUID();
        holds.reserve(eventId, sale, 1, deadline, PRICE);
        holds.pin(eventId, sale);
        holds.expire(eventId, sale, deadline.plusMillis(1));
        assertThat(events.availability(eventId).availableCapacity()).isZero();
    }

    private boolean reserveAfter(CountDownLatch start, Long eventId, UUID id, Instant deadline)
            throws InterruptedException {
        start.await();
        try {
            holds.reserve(eventId, id, 1, deadline, PRICE);
            return true;
        } catch (CapacityUnavailableException exception) {
            return false;
        }
    }

    private Long oneSeatEvent() {
        var event = events.create(new EventRequest("Last seat", null, "Music", "Hall", "Rabat",
                Instant.now().plusSeconds(600), Instant.now().plusSeconds(1200), 1, PRICE));
        return events.publish(event.getId()).getId();
    }
}
