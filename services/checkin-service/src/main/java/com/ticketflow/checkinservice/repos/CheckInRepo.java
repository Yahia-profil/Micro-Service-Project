package com.ticketflow.checkinservice.repos;

import com.ticketflow.checkinservice.entities.CheckIn;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckInRepo extends JpaRepository<CheckIn, Long> {

    Optional<CheckIn> findByTicketCode(String ticketCode);

    List<CheckIn> findByEventIdOrderByCheckedInAtAscIdAsc(Long eventId);
}
