package com.ticketflow.checkinservice.outbox;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxRepo extends JpaRepository<OutboxEvent, Long> {

    /** Oldest first: messages of the same key leave in the order they were written. */
    List<OutboxEvent> findTop50ByPublishedAtIsNullOrderByIdAsc();

    long countByPublishedAtIsNull();
}
