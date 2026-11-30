package com.ticketflow.bookingservice.repos;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface BookingRepo extends JpaRepository<Booking, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findLockedById(@Param("id") Long id);

    @Query("select b.id from Booking b where b.status = :status and b.expiresAt < :deadline order by b.id")
    List<Long> findOverdueIds(@Param("status") BookingStatus status, @Param("deadline") Instant deadline);

    Optional<Booking> findByIdempotencyKey(String idempotencyKey);

    List<Booking> findTop50BySeatReleasePendingTrueOrderByIdAsc();

    @Transactional
    @Modifying
    @Query("update Booking b set b.seatReleasePending = false where b.id = :id")
    void markSeatsReleased(@Param("id") Long id);

    List<Booking> findByCustomerIdOrderByCreatedAtDesc(Long customerId);

    List<Booking> findAllByOrderByCreatedAtDesc();

}
