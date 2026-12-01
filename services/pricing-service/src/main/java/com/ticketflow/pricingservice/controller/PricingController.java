package com.ticketflow.pricingservice.controller;

import com.ticketflow.pricingservice.dto.PromoCodeRequest;
import com.ticketflow.pricingservice.dto.PromoCodeResponse;
import com.ticketflow.pricingservice.dto.QuoteRequest;
import com.ticketflow.pricingservice.dto.QuoteResponse;
import com.ticketflow.pricingservice.dto.RedeemPromoRequest;
import com.ticketflow.pricingservice.dto.RedeemPromoResponse;
import com.ticketflow.pricingservice.service.PricingService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class PricingController {

    private final PricingService pricingService;
    private final boolean promoCreationEnabled;
    private final String redemptionToken;

    public PricingController(
            PricingService pricingService,
            @Value("${pricing.admin.promo-creation-enabled:false}") boolean promoCreationEnabled,
            @Value("${PRICING_REDEMPTION_TOKEN:}") String redemptionToken
    ) {
        this.pricingService = pricingService;
        this.promoCreationEnabled = promoCreationEnabled;
        this.redemptionToken = redemptionToken;
    }

    @PostMapping("/api/pricing/promos")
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

    @GetMapping("/api/pricing/promos")
    public List<PromoCodeResponse> listPromos() {
        return pricingService.listPromos();
    }

    @PostMapping("/api/pricing/quote")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request) {
        return pricingService.calculateQuote(request);
    }

    @PostMapping("/internal/pricing/promos/redeem")
    public RedeemPromoResponse redeemPromo(@RequestHeader(value = "X-Pricing-Token", required = false) String token,
                                          @Valid @RequestBody RedeemPromoRequest request) {
        if (redemptionToken.length() < 32 || token == null || !MessageDigest.isEqual(
                redemptionToken.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An authorized booking service is required");
        }
        return pricingService.redeemPromo(request);
    }
}
