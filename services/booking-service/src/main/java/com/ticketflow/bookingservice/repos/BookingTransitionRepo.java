package com.ticketflow.bookingservice.repos;

import com.ticketflow.bookingservice.entities.BookingTransition;
import com.ticketflow.bookingservice.entities.BookingStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingTransitionRepo extends JpaRepository<BookingTransition, Long> {

    List<BookingTransition> findByBookingIdOrderByAtAsc(Long bookingId);
    @Query("""
            select t from BookingTransition t
            where t.snapshotPublished is null or t.snapshotPublished = false
               or (t.published = false and t.toStatus in :statuses)
            order by t.id
            """)
    List<BookingTransition> findPendingPublications(@Param("statuses") Collection<BookingStatus> statuses,
                                                    Pageable limit);
}
