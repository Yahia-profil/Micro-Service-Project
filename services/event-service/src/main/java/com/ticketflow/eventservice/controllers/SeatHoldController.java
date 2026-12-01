package com.ticketflow.eventservice.controllers;

import com.ticketflow.eventservice.service.SeatHoldService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/events/{eventId}/holds/{holdId}")
class SeatHoldController {
    record HoldRequest(@Min(1) int quantity, @NotNull Instant expiresAt, @NotNull BigDecimal unitPrice) {}

    private final SeatHoldService holds;

    SeatHoldController(SeatHoldService holds) {
        this.holds = holds;
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reserve(@PathVariable Long eventId, @PathVariable UUID holdId, @Valid @RequestBody HoldRequest request) {
        holds.reserve(eventId, holdId, request.quantity(), request.expiresAt(), request.unitPrice());
    }

    @PutMapping("/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void pin(@PathVariable Long eventId, @PathVariable UUID holdId) {
        holds.pin(eventId, holdId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void release(@PathVariable Long eventId, @PathVariable UUID holdId) {
        holds.release(eventId, holdId);
    }
}
