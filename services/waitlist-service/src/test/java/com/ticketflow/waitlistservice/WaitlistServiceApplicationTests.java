package com.ticketflow.waitlistservice;

import com.ticketflow.waitlistservice.entity.WaitlistEntry;
import com.ticketflow.waitlistservice.repository.WaitlistRepository;
import com.ticketflow.waitlistservice.service.WaitlistService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import com.ticketflow.waitlistservice.enums.WaitlistStatus;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.time.Duration;

import com.ticketflow.waitlistservice.repository.WaitlistOfferMessageRepository;

import com.ticketflow.waitlistservice.scheduler.WaitlistExpiryScheduler;

import java.util.UUID;

@SpringBootTest(properties = {
        "spring.config.import=optional:configserver:http://localhost:8888",
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "server.port=0"
})
@AutoConfigureMockMvc
class WaitlistServiceApplicationTests {

    @Autowired
    private WaitlistRepository repository;

    @Autowired
    private WaitlistService waitlistService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WaitlistOfferMessageRepository offerMessages;

    @Autowired
    private WaitlistExpiryScheduler expiryScheduler;

    @Test
    void contextLoads() {
    }

    @Test
    @Transactional
    void rejectsDuplicateSignupForTheSameEvent() {
        repository.saveAndFlush(new WaitlistEntry(7L, 99L, 1L));

        // The same customer can join a different event.
        repository.saveAndFlush(new WaitlistEntry(8L, 99L, 1L));

        assertThrows(DataIntegrityViolationException.class, () ->
                repository.saveAndFlush(new WaitlistEntry(7L, 99L, 2L))
        );
    }

    @Test
    @Transactional
    void repeatedSignupKeepsItsPlaceInTheQueue() {
        WaitlistEntry first = waitlistService.join(20L, 99L);
        WaitlistEntry second = waitlistService.join(20L, 100L);
        WaitlistEntry replay = waitlistService.join(20L, 99L);

        assertEquals(1L, first.getPosition());
        assertEquals(2L, second.getPosition());
        assertEquals(first.getId(), replay.getId());

        var queue = waitlistService.findByEventId(20L);
        assertEquals(2, queue.size());
        assertEquals(first.getId(), queue.get(0).getId());
        assertEquals(second.getId(), queue.get(1).getId());
    }

    @Test
    @Transactional
    void signupReplayLeavesOneWaitingEntryInTheEventQueue() throws Exception {
        String request = """
                {"eventId": 30, "customerId": 99}
                """;

        mockMvc.perform(post("/api/waitlist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.status").value("WAITING"));

        mockMvc.perform(post("/api/waitlist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position").value(1));

        mockMvc.perform(get("/api/waitlist").param("eventId", "30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].customerId").value(99));
    }

    @Test
    void rejectsSignupWithANonPositiveCustomerId() throws Exception {
        mockMvc.perform(post("/api/waitlist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventId": 30, "customerId": 0}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Transactional
    void withdrawsOnlyTheRequestedEntry() throws Exception {
        WaitlistEntry first = waitlistService.join(40L, 99L);
        waitlistService.join(40L, 100L);

        mockMvc.perform(delete("/api/waitlist/{id}", first.getId()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/waitlist").param("eventId", "40"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].customerId").value(100))
                .andExpect(jsonPath("$[0].position").value(2));
    }

    @Test
    void returnsProblemDetailWhenTheEntryDoesNotExist() throws Exception {
        mockMvc.perform(delete("/api/waitlist/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Waitlist entry not found"));
    }

    @Test
    @Transactional
    void offerExpiresAtItsDeadlineAndOnlyOnce() {
        WaitlistEntry entry = waitlistService.join(50L, 99L);
        Instant deadline = Instant.parse("2026-12-05T20:00:00Z");

        entry.offer(deadline);
        repository.saveAndFlush(entry);

        WaitlistEntry offered = repository.findById(entry.getId()).orElseThrow();
        assertEquals(WaitlistStatus.OFFERED, offered.getStatus());
        assertEquals(deadline, offered.getOfferExpiresAt());

        assertFalse(offered.expireIfDue(deadline.minusSeconds(1)));
        assertEquals(WaitlistStatus.OFFERED, offered.getStatus());

        assertTrue(offered.expireIfDue(deadline));
        assertEquals(WaitlistStatus.EXPIRED, offered.getStatus());
        assertFalse(offered.expireIfDue(deadline.plusSeconds(1)));
    }

    @Test
    void passesAnExpiredOfferToTheNextWaitingCustomer() {
        WaitlistEntry first = waitlistService.join(60L, 99L);
        WaitlistEntry second = waitlistService.join(60L, 100L);

        Instant now = Instant.parse("2026-12-05T20:00:00Z");
        Duration offerDuration = Duration.ofMinutes(5);
        Instant deadline = now.plus(offerDuration);

        WaitlistEntry offered = waitlistService
                .offerNext(60L, now, offerDuration)
                .orElseThrow();

        assertEquals(first.getId(), offered.getId());
        assertEquals(WaitlistStatus.OFFERED, offered.getStatus());
        assertTrue(waitlistService.expireDueOffers(deadline.minusSeconds(1), offerDuration).isEmpty());

        var replacements = waitlistService.expireDueOffers(deadline, offerDuration);

        assertEquals(1, replacements.size());
        assertEquals(second.getId(), replacements.getFirst().getId());
        assertEquals(deadline.plus(offerDuration), replacements.getFirst().getOfferExpiresAt());
        assertEquals(WaitlistStatus.EXPIRED, repository.findById(first.getId()).orElseThrow().getStatus());
        assertEquals(WaitlistStatus.OFFERED, repository.findById(second.getId()).orElseThrow().getStatus());
        assertTrue(waitlistService.expireDueOffers(deadline, offerDuration).isEmpty());

        assertEquals(1, offerMessages.findByEntryId(first.getId()).size());

        var replacementMessages = offerMessages.findByEntryId(second.getId());
        assertEquals(1, replacementMessages.size());
        assertEquals(100L, replacementMessages.getFirst().getCustomerId().longValue());
        assertEquals(deadline.plus(offerDuration), replacementMessages.getFirst().getExpiresAt());

    }

    @Test
    @Transactional
    void passesTheOfferToTheNextCustomerWhenTheRecipientWithdraws() throws Exception {
        WaitlistEntry first = waitlistService.join(70L, 99L);
        WaitlistEntry second = waitlistService.join(70L, 100L);

        waitlistService.offerNext(70L, Instant.now(), Duration.ofMinutes(5))
                .orElseThrow();

        mockMvc.perform(delete("/api/waitlist/{id}", first.getId()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/waitlist").param("eventId", "70"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(second.getId().intValue()))
                .andExpect(jsonPath("$[0].status").value("OFFERED"));
    }

    @Test
    @Transactional
    void schedulerExpiresAnOverdueOfferAndOffersTheSeatToTheNextCustomer() {
        WaitlistEntry first = waitlistService.join(80L, 99L);
        WaitlistEntry second = waitlistService.join(80L, 100L);

        waitlistService.offerNext(
                80L, Instant.now().minusSeconds(600), Duration.ofMinutes(5)
        ).orElseThrow();

        expiryScheduler.expireOffers();

        assertEquals(WaitlistStatus.EXPIRED,
                repository.findById(first.getId()).orElseThrow().getStatus());
        assertEquals(WaitlistStatus.OFFERED,
                repository.findById(second.getId()).orElseThrow().getStatus());
        assertEquals(1, offerMessages.findByEntryId(second.getId()).size());
    }

    @Test
    void replayingASeatReleaseDoesNotOfferTheSameSeatAgain() {
        WaitlistEntry first = waitlistService.join(90L, 99L);
        WaitlistEntry second = waitlistService.join(90L, 100L);
        UUID messageId = UUID.randomUUID();
        Instant now = Instant.now();

        assertTrue(waitlistService.handleSeatReleased(messageId, 90L, now).isEmpty());
        assertTrue(offerMessages.findByEntryId(first.getId()).isEmpty());

        waitlistService.activate(90L);
        waitlistService.activate(90L);

        assertEquals(WaitlistStatus.OFFERED,
                repository.findById(first.getId()).orElseThrow().getStatus());
        assertTrue(waitlistService.handleSeatReleased(messageId, 90L, now).isEmpty());

        assertEquals(WaitlistStatus.WAITING,
                repository.findById(second.getId()).orElseThrow().getStatus());
        assertEquals(1, offerMessages.findByEntryId(first.getId()).size());
        assertTrue(offerMessages.findByEntryId(second.getId()).isEmpty());
    }
}