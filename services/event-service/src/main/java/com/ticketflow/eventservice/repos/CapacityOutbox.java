package com.ticketflow.eventservice.repos;

import com.ticketflow.eventservice.entities.CapacityMessage;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CapacityOutbox extends JpaRepository<CapacityMessage, Long> {
    List<CapacityMessage> findTop50ByOrderByIdAsc();
}
