package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.clients.EventClient;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.repos.BookingRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "ticketflow.booking.seat-release-enabled", matchIfMissing = true)
class SeatReleaseWorker {
    private static final Logger LOG = LoggerFactory.getLogger(SeatReleaseWorker.class);
    private final BookingRepo bookings;
    private final EventClient events;

    SeatReleaseWorker(BookingRepo bookings, EventClient events) {
        this.bookings = bookings;
        this.events = events;
    }

    @Scheduled(fixedDelayString = "${ticketflow.booking.seat-release-interval:2000}")
    void releaseSeats() {
        for (Booking booking : bookings.findTop50BySeatReleasePendingTrueOrderByIdAsc()) {
            try {
                events.releaseHold(booking.getEventId(), booking.getSeatHoldId());
                bookings.markSeatsReleased(booking.getId());
            } catch (RuntimeException exception) {
                LOG.warn("Seat release remains pending for booking {}", booking.getId(), exception);
            }
        }
    }
}
