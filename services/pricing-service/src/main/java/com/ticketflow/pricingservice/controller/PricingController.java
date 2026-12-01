package com.ticketflow.pricingservice.controller;

import com.ticketflow.pricingservice.dto.PromoCodeRequest;
import com.ticketflow.pricingservice.dto.PromoCodeResponse;
import com.ticketflow.pricingservice.dto.QuoteRequest;
import com.ticketflow.pricingservice.dto.QuoteResponse;
import com.ticketflow.pricingservice.dto.RedeemPromoRequest;
import com.ticketflow.pricingservice.dto.RedeemPromoResponse;
import com.ticketflow.pricingservice.service.PricingService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/pricing")
public class PricingController {

    private final PricingService pricingService;
    private final boolean promoCreationEnabled;

    public PricingController(
            PricingService pricingService,
            @Value("${pricing.admin.promo-creation-enabled:false}") boolean promoCreationEnabled
    ) {
        this.pricingService = pricingService;
        this.promoCreationEnabled = promoCreationEnabled;
    }

    @PostMapping("/promos")
    public ResponseEntity<PromoCodeResponse> createPromo(@Valid @RequestBody PromoCodeRequest request) {
        if (!promoCreationEnabled) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Public promo creation is disabled until server-side authentication is configured"
            );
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

    @PostMapping("/promos/redeem")
    public RedeemPromoResponse redeemPromo(@Valid @RequestBody RedeemPromoRequest request) {
        return pricingService.redeemPromo(request);
    }
}