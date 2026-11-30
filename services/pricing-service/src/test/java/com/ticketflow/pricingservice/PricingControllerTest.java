package com.ticketflow.pricingservice;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ticketflow.pricingservice.service.PricingService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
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

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void shouldCreatePromoWithAdminHeaderAndListIt() throws Exception {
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
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("EARLY10"))
                .andExpect(jsonPath("$.percentage").value(10.0));

        mockMvc.perform(get("/api/pricing/promos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code", hasItem("EARLY10")));
    }

    @Test
    void shouldRejectPromoCreationWithoutAdminHeader() throws Exception {
        Instant from = Instant.now().minus(1, ChronoUnit.DAYS);
        Instant to = Instant.now().plus(7, ChronoUnit.DAYS);

        String body = """
                {
                  "code": "ADMINONLY",
                  "percentage": 15.00,
                  "validFrom": "%s",
                  "validTo": "%s",
                  "maxUses": 10
                }
                """.formatted(from, to);

        mockMvc.perform(post("/api/pricing/promos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldApplyValidPromoCodeAndPublishEvent() throws Exception {
        Instant from = Instant.now().minus(1, ChronoUnit.DAYS);
        Instant to = Instant.now().plus(7, ChronoUnit.DAYS);

        String createBody = """
                {
                  "code": "PROMO20",
                  "percentage": 20.00,
                  "validFrom": "%s",
                  "validTo": "%s",
                  "maxUses": 5
                }
                """.formatted(from, to);

        mockMvc.perform(post("/api/pricing/promos")
                        .header("X-Admin-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated());

        String quoteBody = """
                {
                  "eventId": 1,
                  "quantity": 2,
                  "unitPrice": 500.00,
                  "promoCode": "PROMO20"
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

        verify(kafkaTemplate).send(eq(PricingService.TOPIC_PROMO_REDEEMED), eq("PROMO20"), any(String.class));
    }

    @Test
    void shouldReturnPromoNotAppliedWhenExpiredOrUnknown() throws Exception {
        Instant expiredFrom = Instant.now().minus(10, ChronoUnit.DAYS);
        Instant expiredTo = Instant.now().minus(2, ChronoUnit.DAYS);

        String createExpiredBody = """
                {
                  "code": "EXPIRED10",
                  "percentage": 10.00,
                  "validFrom": "%s",
                  "validTo": "%s",
                  "maxUses": 10
                }
                """.formatted(expiredFrom, expiredTo);

        mockMvc.perform(post("/api/pricing/promos")
                        .header("X-Admin-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createExpiredBody))
                .andExpect(status().isCreated());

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
                .andExpect(status().isBadRequest());
    }
}