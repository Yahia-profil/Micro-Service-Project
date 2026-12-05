package com.ticketflow.waitlistservice.service;

import com.ticketflow.waitlistservice.entity.WaitlistEntry;
import com.ticketflow.waitlistservice.repository.WaitlistRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

import com.ticketflow.waitlistservice.enums.WaitlistStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;

import com.ticketflow.waitlistservice.entity.WaitlistOfferMessage;
import com.ticketflow.waitlistservice.repository.WaitlistOfferMessageRepository;
import org.springframework.beans.factory.annotation.Value;

import com.ticketflow.waitlistservice.entity.ProcessedSeatRelease;
import com.ticketflow.waitlistservice.repository.ProcessedSeatReleaseRepository;

import java.util.UUID;

import com.ticketflow.waitlistservice.entity.ActiveWaitlist;
import com.ticketflow.waitlistservice.repository.ActiveWaitlistRepository;

@Service
public class WaitlistServiceImpl implements WaitlistService {

    private final WaitlistRepository repository;

    private final TransactionTemplate transactions;

    private final WaitlistOfferMessageRepository offerMessages;

    private final Duration offerDuration;

    private final ProcessedSeatReleaseRepository processedSeatReleases;

    private final ActiveWaitlistRepository activeWaitlists;



    public WaitlistServiceImpl(
            WaitlistRepository repository,
            TransactionTemplate transactions,
            WaitlistOfferMessageRepository offerMessages,
            ProcessedSeatReleaseRepository processedSeatReleases,
            ActiveWaitlistRepository activeWaitlists,
            @Value("${waitlist.offer.duration:PT5M}") Duration offerDuration
    ) {
        this.repository = repository;
        this.transactions = transactions;
        this.offerMessages = offerMessages;
        this.processedSeatReleases = processedSeatReleases;
        this.offerDuration = offerDuration;
        this.activeWaitlists = activeWaitlists;
    }

    @Override
    public synchronized WaitlistEntry join(Long eventId, Long customerId) {
        Optional<WaitlistEntry> existing =
                repository.findByEventIdAndCustomerId(eventId, customerId);

        if (existing.isPresent()) {
            return existing.get();
        }

        long nextPosition = repository.findFirstByEventIdOrderByPositionDesc(eventId)
                .map(entry -> entry.getPosition() + 1)
                .orElse(1L);

        return repository.saveAndFlush(
                new WaitlistEntry(eventId, customerId, nextPosition)
        );
    }

    @Override
    public List<WaitlistEntry> findByEventId(Long eventId) {
        return repository.findByEventIdOrderByPositionAscIdAsc(eventId);
    }

    @Override
    public synchronized boolean withdraw(Long id) {
        return Boolean.TRUE.equals(transactions.execute(transaction -> {
            Optional<WaitlistEntry> entry = repository.findById(id);
            if (entry.isEmpty()) {
                return false;
            }

            WaitlistEntry withdrawn = entry.get();
            repository.delete(withdrawn);

            if (withdrawn.getStatus() == WaitlistStatus.OFFERED) {
                Instant now = Instant.now();
                offerFirstWaiting(withdrawn.getEventId(), now.plus(offerDuration));
            }

            return true;
        }));
    }

    @Override
    public synchronized Optional<WaitlistEntry> offerNext(
            Long eventId, Instant now, Duration offerDuration
    ) {
        return transactions.execute(transaction ->
                offerFirstWaiting(eventId, now.plus(offerDuration))
        );
    }

    @Override
    public synchronized List<WaitlistEntry> expireDueOffers(
            Instant now, Duration offerDuration
    ) {
        return transactions.execute(transaction -> {
            List<WaitlistEntry> expiredOffers = repository
                    .findByStatusAndOfferExpiresAtLessThanEqualOrderByOfferExpiresAtAscIdAsc(
                            WaitlistStatus.OFFERED, now
                    );
            List<WaitlistEntry> replacements = new ArrayList<>();

            for (WaitlistEntry entry : expiredOffers) {
                if (entry.expireIfDue(now)) {
                    offerFirstWaiting(entry.getEventId(), now.plus(offerDuration))
                            .ifPresent(replacements::add);
                }
            }

            return replacements;
        });
    }

    private Optional<WaitlistEntry> offerFirstWaiting(Long eventId, Instant deadline) {
        return repository.findFirstByEventIdAndStatusOrderByPositionAscIdAsc(
                eventId, WaitlistStatus.WAITING
        ).map(entry -> {
            entry.offer(deadline);
            WaitlistEntry saved = repository.saveAndFlush(entry);
            offerMessages.save(new WaitlistOfferMessage(saved, Instant.now()));
            return saved;
        });
    }

    @Override
    public synchronized void activate(Long eventId) {
        transactions.executeWithoutResult(transaction -> {
            if (!activeWaitlists.existsById(eventId)) {
                activeWaitlists.save(new ActiveWaitlist(eventId));
            }

            Instant deadline = Instant.now().plus(offerDuration);
            for (ProcessedSeatRelease release :
                    processedSeatReleases.findByEventIdAndProcessedFalse(eventId)) {
                offerFirstWaiting(eventId, deadline);
                release.markProcessed();
            }
        });
    }

    @Override
    public synchronized Optional<WaitlistEntry> handleSeatReleased(
            UUID messageId, Long eventId, Instant now
    ) {
        return transactions.execute(transaction -> {
            ProcessedSeatRelease release = processedSeatReleases.findById(messageId)
                    .orElseGet(() -> processedSeatReleases.save(
                            new ProcessedSeatRelease(messageId, eventId)
                    ));

            if (release.isProcessed() || !activeWaitlists.existsById(eventId)) {
                return Optional.empty();
            }

            Optional<WaitlistEntry> offered = offerFirstWaiting(
                    eventId, now.plus(offerDuration)
            );
            release.markProcessed();
            return offered;
        });
    }

    @Override
    public synchronized void bookingConfirmed(Long eventId, Long customerId, Instant confirmedAt) {
        transactions.executeWithoutResult(transaction ->
                repository.findByEventIdAndCustomerId(eventId, customerId)
                        .ifPresent(entry -> entry.convertIfOffered(confirmedAt)));
    }

}
