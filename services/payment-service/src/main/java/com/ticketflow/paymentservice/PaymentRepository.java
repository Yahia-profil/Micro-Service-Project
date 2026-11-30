package com.ticketflow.paymentservice;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByIdempotencyKey(String key);
    List<Payment> findByBookingIdAndClosedWithoutPaymentFalseOrderByIdDesc(Long bookingId);
    List<Payment> findTop50ByPublishedFalseOrderByIdAsc();
}
