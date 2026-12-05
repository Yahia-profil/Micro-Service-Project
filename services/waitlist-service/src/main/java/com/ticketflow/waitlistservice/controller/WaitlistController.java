package com.ticketflow.waitlistservice.controller;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import com.ticketflow.waitlistservice.dto.WaitlistJoinRequest;
import com.ticketflow.waitlistservice.dto.WaitlistResponse;
import com.ticketflow.waitlistservice.service.WaitlistService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;

@RestController
@ConditionalOnProperty(name = "ticketflow.demo.customer-api", havingValue = "true")
@RequestMapping("/api/waitlist")
public class WaitlistController {

    private final WaitlistService service;

    public WaitlistController(WaitlistService service) {
        this.service = service;
    }

    @PostMapping
    public WaitlistResponse join(@Valid @RequestBody WaitlistJoinRequest request) {
        return WaitlistResponse.from(service.join(request.eventId(), request.customerId()));
    }

    @GetMapping
    public List<WaitlistResponse> list(
            @RequestParam("eventId") @Positive Long eventId
    ) {
        return service.findByEventId(eventId).stream()
                .map(WaitlistResponse::from)
                .toList();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> withdraw(@PathVariable("id") @Positive Long id) {
        if (service.withdraw(id)) {
            return ResponseEntity.noContent().build();
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND, "Waitlist entry not found"
        );
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }
}
