package com.ticketflow.ticketservice.repos;

import com.ticketflow.ticketservice.entities.BookingCancellation;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingCancellationRepo extends JpaRepository<BookingCancellation, Long> {

    boolean existsByBookingId(Long bookingId);
}
