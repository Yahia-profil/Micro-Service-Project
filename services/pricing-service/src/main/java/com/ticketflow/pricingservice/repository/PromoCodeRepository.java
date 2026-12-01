package com.ticketflow.pricingservice.repository;

import com.ticketflow.pricingservice.model.PromoCode;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PromoCodeRepository extends JpaRepository<PromoCode, Long> {

    Optional<PromoCode> findByCode(String code);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE PromoCode p
               SET p.usedCount = p.usedCount + 1
             WHERE p.code = :code
               AND p.usedCount < p.maxUses
               AND p.validFrom <= :now
               AND p.validTo >= :now
            """)
    int incrementUsedCountIfEligible(
            @Param("code") String code,
            @Param("now") Instant now
    );
}