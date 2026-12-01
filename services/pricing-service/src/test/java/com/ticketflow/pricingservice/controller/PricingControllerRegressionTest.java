package com.ticketflow.pricingservice.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ticketflow.pricingservice.dto.PromoCodeRequest;
import com.ticketflow.pricingservice.service.PricingService;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class PricingControllerRegressionTest {

    @Mock
    private PricingService pricingService;

    @Test
    void createPromoShouldReturnForbiddenWhenPublicCreationDisabled() {
        PricingController controller = new PricingController(pricingService, "", "");
        PromoCodeRequest request = new PromoCodeRequest(
                "NEW10",
                new BigDecimal("10.00"),
                Instant.parse("2026-12-01T00:00:00Z"),
                Instant.parse("2026-12-31T23:59:59Z"),
                10
        );

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> controller.createPromo(null, request)
        );

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(pricingService, never()).createPromo(any());
    }
}
