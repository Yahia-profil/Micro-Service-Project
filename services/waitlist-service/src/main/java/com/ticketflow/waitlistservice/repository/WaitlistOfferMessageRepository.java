package com.ticketflow.waitlistservice.repository;

import com.ticketflow.waitlistservice.entity.WaitlistOfferMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WaitlistOfferMessageRepository
        extends JpaRepository<WaitlistOfferMessage, UUID> {

    List<WaitlistOfferMessage> findByEntryId(Long entryId);
    List<WaitlistOfferMessage> findTop50ByOrderByOccurredAtAscIdAsc();
}
