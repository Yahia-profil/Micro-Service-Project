package com.ticketflow.ticketservice.repos;

import com.ticketflow.ticketservice.entities.Ticket;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketRepo extends JpaRepository<Ticket, Long> {

    Optional<Ticket> findByBookingId(Long bookingId);

    Optional<Ticket> findByCode(String code);
}
