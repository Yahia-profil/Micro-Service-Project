package com.ticketflow.waitlistservice.repository;

import com.ticketflow.waitlistservice.entity.ActiveWaitlist;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActiveWaitlistRepository extends JpaRepository<ActiveWaitlist, Long> {
}