package com.ticketflow.paymentservice;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/payments")
class PaymentController {
    record Request(@NotNull @Positive Long bookingId, @NotNull @Positive Long customerId,
                   @NotNull @Positive @Digits(integer = 14, fraction = 2) BigDecimal amount,
                   @NotBlank @Size(max = 128) String idempotencyKey, Payment.Outcome forceOutcome) {}

    record Response(Long id, Long bookingId, Payment.Outcome status, BigDecimal amount,
                    String providerRef, Instant createdAt) {
        static Response from(Payment payment) {
            return new Response(payment.id, payment.bookingId, payment.status, payment.amount,
                    payment.providerRef(), payment.createdAt);
        }
    }

    private final PaymentRepository payments;

    PaymentController(PaymentRepository payments) {
        this.payments = payments;
    }

    @PostMapping
    ResponseEntity<Response> create(@Valid @RequestBody Request request) {
        Payment.Outcome outcome = request.forceOutcome() == null
                ? Payment.Outcome.APPROVED : request.forceOutcome();
        Payment existing = payments.findByIdempotencyKey(request.idempotencyKey()).orElse(null);
        if (existing != null) {
            return replay(existing, request, outcome);
        }

        Payment payment;
        try {
            payment = payments.saveAndFlush(new Payment(request.bookingId(), request.customerId(),
                    request.amount(), request.idempotencyKey(), outcome));
        } catch (DataIntegrityViolationException exception) {
            Payment winner = payments.findByIdempotencyKey(request.idempotencyKey())
                    .orElseThrow(() -> exception);
            return replay(winner, request, outcome);
        }
        return ResponseEntity.created(URI.create("/api/payments/" + payment.id)).body(Response.from(payment));
    }

    private ResponseEntity<Response> replay(Payment existing, Request request, Payment.Outcome outcome) {
        if (!existing.bookingId.equals(request.bookingId()) || !existing.customerId.equals(request.customerId())
                || existing.amount.compareTo(request.amount()) != 0 || existing.status != outcome) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key already used with a different payment");
        }
        return ResponseEntity.ok(Response.from(existing));
    }

    @GetMapping("/{id}")
    Response get(@PathVariable Long id) {
        return payments.findById(id).map(Response::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
    }

    @GetMapping
    List<Response> list(@RequestParam @Positive Long bookingId) {
        return payments.findByBookingIdOrderByIdDesc(bookingId).stream().map(Response::from).toList();
    }
}
