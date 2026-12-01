package com.ticketflow.pricingservice.repository;

import com.ticketflow.pricingservice.model.PromoRedemption;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PromoRedemptionRepository extends JpaRepository<PromoRedemption, Long> {
    Optional<PromoRedemption> findByIdempotencyKey(String idempotencyKey);
}