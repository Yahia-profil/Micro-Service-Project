package com.ticketflow.pricingservice.controller;

import com.ticketflow.pricingservice.dto.PromoCodeRequest;
import com.ticketflow.pricingservice.dto.PromoCodeResponse;
import com.ticketflow.pricingservice.dto.QuoteRequest;
import com.ticketflow.pricingservice.dto.QuoteResponse;
import com.ticketflow.pricingservice.service.PricingService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/pricing")
public class PricingController {

    private final PricingService pricingService;
    private final String expectedAdminRole;

    public PricingController(
            PricingService pricingService,
            @Value("${pricing.admin.role-header-value:ADMIN}") String expectedAdminRole
    ) {
        this.pricingService = pricingService;
        this.expectedAdminRole = expectedAdminRole;
    }

    @PostMapping("/promos")
    public ResponseEntity<PromoCodeResponse> createPromo(
            @RequestHeader(value = "X-Admin-Role", required = false) String adminRole,
            @Valid @RequestBody PromoCodeRequest request
    ) {
        if (adminRole == null || !expectedAdminRole.equalsIgnoreCase(adminRole.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin role required to create promo codes");
        }
        PromoCodeResponse created = pricingService.createPromo(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/promos")
    public List<PromoCodeResponse> listPromos() {
        return pricingService.listPromos();
    }

    @PostMapping("/quote")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request) {
        return pricingService.calculateQuote(request);
    }
}