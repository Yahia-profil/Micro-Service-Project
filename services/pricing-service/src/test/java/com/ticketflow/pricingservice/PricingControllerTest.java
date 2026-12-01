package com.ticketflow.pricingservice;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.pricingservice.model.PromoCode;
import com.ticketflow.pricingservice.repository.PromoCodeRepository;
import com.ticketflow.pricingservice.service.PricingService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class PricingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PromoCodeRepository promoCodeRepository;

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void shouldRejectPublicPromoCreationByDefaultEvenWithAdminHeader() throws Exception {
        Instant from = Instant.now().minus(1, ChronoUnit.DAYS);
        Instant to = Instant.now().plus(7, ChronoUnit.DAYS);

        String body = """
                {
                  "code": "EARLY10",
                  "percentage": 10.00,
                  "validFrom": "%s",
                  "validTo": "%s",
                  "maxUses": 50
                }
                """.formatted(from, to);

        mockMvc.perform(post("/api/pricing/promos")
                        .header("X-Admin-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldListExistingPromos() throws Exception {
        if (promoCodeRepository.findByCode("LIST10").isEmpty()) {
            promoCodeRepository.save(new PromoCode(
                    "LIST10",
                    new BigDecimal("10.00"),
                    Instant.now().minus(1, ChronoUnit.DAYS),
                    Instant.now().plus(7, ChronoUnit.DAYS),
                    50,
                    0
            ));
        }

        mockMvc.perform(get("/api/pricing/promos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", hasItem("LIST10")));
    }

    @Test
    void shouldCalculateQuoteWithoutConsumingPromoOrPublishingEvent() throws Exception {
        if (promoCodeRepository.findByCode("QUOTE20").isEmpty()) {
            promoCodeRepository.save(new PromoCode(
                    "QUOTE20",
                    new BigDecimal("20.00"),
                    Instant.now().minus(1, ChronoUnit.DAYS),
                    Instant.now().plus(7, ChronoUnit.DAYS),
                    5,
                    0
            ));
        }

        String quoteBody = """
                {
                  "eventId": 1,
                  "quantity": 2,
                  "unitPrice": 500.00,
                  "promoCode": "QUOTE20"
                }
                """;

        mockMvc.perform(post("/api/pricing/quote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quoteBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unitPrice").value(500.0))
                .andExpect(jsonPath("$.discount").value(200.0))
                .andExpect(jsonPath("$.total").value(800.0))
                .andExpect(jsonPath("$.promoApplied").value(true));

        PromoCode reloaded = promoCodeRepository.findByCode("QUOTE20").orElseThrow();
        assertEquals(0, reloaded.getUsedCount());
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    void shouldRedeemPromoIdempotentlyAndPublishKafkaEvent() throws Exception {
        if (promoCodeRepository.findByCode("PROMO20").isEmpty()) {
            promoCodeRepository.save(new PromoCode(
                    "PROMO20",
                    new BigDecimal("20.00"),
                    Instant.now().minus(1, ChronoUnit.DAYS),
                    Instant.now().plus(7, ChronoUnit.DAYS),
                    5,
                    0
            ));
        }

        String redeemBody = """
                {
                  "idempotencyKey": "booking-redeem-20",
                  "bookingId": "BK-20",
                  "promoCode": "PROMO20",
                  "unitPrice": 500.00,
                  "quantity": 2
                }
                """;

        mockMvc.perform(post("/api/pricing/promos/redeem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(redeemBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.promoApplied").value(true))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andExpect(jsonPath("$.discount").value(200.0))
                .andExpect(jsonPath("$.total").value(800.0))
                .andExpect(jsonPath("$.eventId").isNotEmpty());

        // Rejeu idempotent : ne doit pas re-consommer ni republier Kafka
        mockMvc.perform(post("/api/pricing/promos/redeem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(redeemBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.promoApplied").value(true))
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.total").value(800.0));

        PromoCode reloaded = promoCodeRepository.findByCode("PROMO20").orElseThrow();
        assertEquals(1, reloaded.getUsedCount());

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate, times(1)).send(
                eq(PricingService.TOPIC_PROMO_REDEEMED),
                eq("PROMO20"),
                payloadCaptor.capture()
        );
        String payload = payloadCaptor.getValue();
        org.junit.jupiter.api.Assertions.assertTrue(payload.contains("\"eventVersion\":1"));
        org.junit.jupiter.api.Assertions.assertTrue(payload.contains("\"promoCode\":\"PROMO20\""));
    }

    @Test
    void shouldReturnPromoNotAppliedWhenExpiredOrUnknown() throws Exception {
        if (promoCodeRepository.findByCode("EXPIRED10").isEmpty()) {
            promoCodeRepository.save(new PromoCode(
                    "EXPIRED10",
                    new BigDecimal("10.00"),
                    Instant.now().minus(10, ChronoUnit.DAYS),
                    Instant.now().minus(2, ChronoUnit.DAYS),
                    10,
                    0
            ));
        }

        mockMvc.perform(post("/api/pricing/quote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": 1,
                                  "quantity": 2,
                                  "unitPrice": 500.00,
                                  "promoCode": "EXPIRED10"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discount").value(0.0))
                .andExpect(jsonPath("$.total").value(1000.0))
                .andExpect(jsonPath("$.promoApplied").value(false));

        mockMvc.perform(post("/api/pricing/quote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": 1,
                                  "quantity": 2,
                                  "unitPrice": 500.00,
                                  "promoCode": "UNKNOWN99"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discount").value(0.0))
                .andExpect(jsonPath("$.total").value(1000.0))
                .andExpect(jsonPath("$.promoApplied").value(false));
    }

    @Test
    void shouldReturnBadRequestWhenQuantityIsZero() throws Exception {
        mockMvc.perform(post("/api/pricing/quote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": 1,
                                  "quantity": 0,
                                  "unitPrice": 500.00,
                                  "promoCode": "EARLY10"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title", containsString("Validation")));
    }
}