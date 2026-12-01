package com.ticketflow.checkinservice.repos;

import com.ticketflow.checkinservice.entities.RevokedBooking;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RevokedBookingRepo extends JpaRepository<RevokedBooking, Long> {

    Optional<RevokedBooking> findByBookingId(Long bookingId);

    boolean existsByBookingId(Long bookingId);
}
