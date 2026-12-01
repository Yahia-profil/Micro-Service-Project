package com.ticketflow.pricingservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.pricingservice.dto.PromoCodeRequest;
import com.ticketflow.pricingservice.dto.QuoteRequest;
import com.ticketflow.pricingservice.dto.QuoteResponse;
import com.ticketflow.pricingservice.dto.RedeemPromoRequest;
import com.ticketflow.pricingservice.dto.RedeemPromoResponse;
import com.ticketflow.pricingservice.model.PromoCode;
import com.ticketflow.pricingservice.model.PromoRedemption;
import com.ticketflow.pricingservice.repository.PromoCodeRepository;
import com.ticketflow.pricingservice.repository.PromoRedemptionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;

@ExtendWith(MockitoExtension.class)
class PricingServiceRegressionTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-01T10:00:00Z");

    @Mock
    private PromoCodeRepository promoCodeRepository;

    @Mock
    private PromoRedemptionRepository promoRedemptionRepository;

    @Mock
    private ObjectProvider<KafkaTemplate<String, String>> kafkaTemplateProvider;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private Clock clock;
    private PricingService pricingService;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        when(kafkaTemplateProvider.getIfAvailable()).thenReturn(kafkaTemplate);
        pricingService = new PricingService(
                promoCodeRepository,
                promoRedemptionRepository,
                kafkaTemplateProvider,
                clock
        );
    }

    @Test
    void quoteShouldNotConsumeUsageOrPublishKafkaEvent() {
        PromoCode promo = new PromoCode(
                "SAVE10",
                new BigDecimal("10.00"),
                FIXED_NOW.minusSeconds(3600),
                FIXED_NOW.plusSeconds(3600),
                5,
                0
        );
        when(promoCodeRepository.findByCode("SAVE10")).thenReturn(Optional.of(promo));

        QuoteRequest request = new QuoteRequest(100L, 2, new BigDecimal("50.00"), "SAVE10");        QuoteResponse response = pricingService.calculateQuote(request);

        assertTrue(response.promoApplied());
        assertEquals(0, new BigDecimal("10.00").compareTo(response.discount()));
        assertEquals(0, new BigDecimal("90.00").compareTo(response.total()));
        assertEquals(0, promo.getUsedCount());
        verify(promoCodeRepository, never()).incrementUsedCountIfEligible(any(), any());
        verify(kafkaTemplate, never()).send(any(), any(), any());
    }

    @Test
    void redeemPromoShouldBeAtomicAndRespectMaxUses() {
        PromoCode promo = new PromoCode(
                "VIP20",
                new BigDecimal("20.00"),
                FIXED_NOW.minusSeconds(3600),
                FIXED_NOW.plusSeconds(3600),
                1,
                0
        );
        AtomicInteger remainingUses = new AtomicInteger(1);

        when(promoCodeRepository.findByCode("VIP20")).thenReturn(Optional.of(promo));
        when(promoCodeRepository.incrementUsedCountIfEligible(eq("VIP20"), eq(FIXED_NOW)))
                .thenAnswer(inv -> remainingUses.getAndDecrement() > 0 ? 1 : 0);
        when(promoRedemptionRepository.findByIdempotencyKey("booking-1")).thenReturn(Optional.empty());
        when(promoRedemptionRepository.findByIdempotencyKey("booking-2")).thenReturn(Optional.empty());
        when(promoRedemptionRepository.saveAndFlush(any(PromoRedemption.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        RedeemPromoResponse first = pricingService.redeemPromo(
                new RedeemPromoRequest("booking-1", "B-1", "vip20", new BigDecimal("100.00"), 1)
        );
        RedeemPromoResponse second = pricingService.redeemPromo(
                new RedeemPromoRequest("booking-2", "B-2", "VIP20", new BigDecimal("100.00"), 1)
        );

        assertTrue(first.promoApplied());
        assertFalse(first.idempotentReplay());
        assertNotNull(first.eventId());
        assertEquals(0, new BigDecimal("80.00").compareTo(first.total()));

        assertFalse(second.promoApplied());
        assertFalse(second.idempotentReplay());
        assertNull(second.eventId());
        assertEquals(0, new BigDecimal("100.00").compareTo(second.total()));
    }

    @Test
    void redeemPromoShouldBeIdempotentOnReplayAndPublishStandardKafkaEnvelope() {
        PromoCode promo = new PromoCode(
                "FEST25",
                new BigDecimal("25.00"),
                FIXED_NOW.minusSeconds(3600),
                FIXED_NOW.plusSeconds(3600),
                10,
                0
        );
        UUID fixedEventId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        PromoRedemption storedRedemption = new PromoRedemption(
                "idem-key-42",
                "BK-42",
                "FEST25",
                fixedEventId,
                2,
                new BigDecimal("40.00"),
                new BigDecimal("20.00"),
                new BigDecimal("60.00"),
                FIXED_NOW
        );

        when(promoCodeRepository.findByCode("FEST25")).thenReturn(Optional.of(promo));
        when(promoCodeRepository.incrementUsedCountIfEligible(eq("FEST25"), eq(FIXED_NOW))).thenReturn(1);
        when(promoRedemptionRepository.findByIdempotencyKey("idem-key-42"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(storedRedemption));
        when(promoRedemptionRepository.saveAndFlush(any(PromoRedemption.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        RedeemPromoResponse initial = pricingService.redeemPromo(
                new RedeemPromoRequest("idem-key-42", "BK-42", "fest25", new BigDecimal("40.00"), 2)
        );
        RedeemPromoResponse replay = pricingService.redeemPromo(
                new RedeemPromoRequest("idem-key-42", "BK-42", "fest25", new BigDecimal("40.00"), 2)
        );

        assertTrue(initial.promoApplied());
        assertFalse(initial.idempotentReplay());
        assertNotNull(initial.eventId());
        UUID.fromString(initial.eventId().toString());

        assertTrue(replay.promoApplied());
        assertTrue(replay.idempotentReplay());
        assertEquals(storedRedemption.getEventId(), replay.eventId());
        assertEquals(0, new BigDecimal("60.00").compareTo(replay.total()));

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate, atLeastOnce()).send(
                eq("ticketflow.promo.redeemed"),
                eq("FEST25"),
                payloadCaptor.capture()
        );
        String jsonPayload = payloadCaptor.getValue();
        assertTrue(jsonPayload.contains("\"eventVersion\":1"));
        assertTrue(jsonPayload.contains("\"promoCode\":\"FEST25\""));
        assertTrue(jsonPayload.contains("\"eventId\":\"" + initial.eventId() + "\""));
    }

    @Test
    void createPromoShouldValidateDates() {
        PromoCodeRequest invalidDates = new PromoCodeRequest(
                "BAD",
                new BigDecimal("15.00"),
                FIXED_NOW.plusSeconds(3600),
                FIXED_NOW,
                5
        );
        org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> pricingService.createPromo(invalidDates)
        );
    }
}