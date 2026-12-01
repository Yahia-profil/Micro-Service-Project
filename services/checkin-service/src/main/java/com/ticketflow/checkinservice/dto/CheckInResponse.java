package com.ticketflow.checkinservice.dto;

import com.ticketflow.checkinservice.entities.CheckIn;
import java.time.Instant;

public record CheckInResponse(
        String ticketCode,
        Long bookingId,
        Long eventId,
        String gate,
        Instant checkedInAt) {

    public static CheckInResponse from(CheckIn c) {
        return new CheckInResponse(c.getTicketCode(), c.getBookingId(), c.getEventId(), c.getGate(),
                c.getCheckedInAt());
    }
}
