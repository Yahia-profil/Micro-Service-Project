package com.ticketflow.bookingservice.service;

import com.ticketflow.bookingservice.clients.EventClient;
import com.ticketflow.bookingservice.clients.EventResponse;
import com.ticketflow.bookingservice.clients.PaymentClient;
import com.ticketflow.bookingservice.clients.PricingClient;
import com.ticketflow.bookingservice.dto.BookingRequest;
import com.ticketflow.bookingservice.dto.PaymentRequest;
import com.ticketflow.bookingservice.dto.TransitionResponse;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.entities.BookingTransition;
import com.ticketflow.bookingservice.entities.PaymentOutcome;
import com.ticketflow.bookingservice.exceptions.BookingNotFoundException;
import com.ticketflow.bookingservice.exceptions.IdempotencyConflictException;
import com.ticketflow.bookingservice.exceptions.InvalidBookingStateException;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.repos.BookingTransitionRepo;
import feign.FeignException;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the reservation lifecycle. The valid transitions are declared here and every change
 * is written to {@code booking_transitions}, so a booking can always be explained
 * (rule of management 3).
 */
@Service
@Transactional
public class BookingService {
    private static final Logger LOG = LoggerFactory.getLogger(BookingService.class);

    private static final Map<BookingStatus, Set<BookingStatus>> ALLOWED = Map.of(
            BookingStatus.PENDING_PAYMENT, EnumSet.of(
                    BookingStatus.CONFIRMED,
                    BookingStatus.PAYMENT_FAILED,
                    BookingStatus.EXPIRED,
                    BookingStatus.CANCELLED),
            BookingStatus.PAYMENT_FAILED, EnumSet.of(BookingStatus.CANCELLED),
            BookingStatus.CONFIRMED, EnumSet.of(BookingStatus.CANCELLED));

    private final BookingRepo bookings;
    private final BookingTransitionRepo transitions;
    private final EventClient eventClient;
    private final Duration holdDuration;
    private final PaymentClient paymentClient;
    private final String paymentMode;
    private final PricingClient pricingClient;
    private final String pricingToken;

    public BookingService(BookingRepo bookings,
                          BookingTransitionRepo transitions,
                          EventClient eventClient,
                          @Value("${ticketflow.booking.hold-duration:PT15M}") String holdDuration,
                          PaymentClient paymentClient,
                          @Value("${payment.mode:local}") String paymentMode,
                          PricingClient pricingClient,
                          @Value("${PRICING_REDEMPTION_TOKEN:}") String pricingToken) {
        this.holdDuration = Duration.parse(holdDuration);
        if (this.holdDuration.isZero() || this.holdDuration.isNegative()) {
            throw new IllegalArgumentException("ticketflow.booking.hold-duration must be positive");
        }
        this.bookings = bookings;
        this.transitions = transitions;
        this.eventClient = eventClient;
        this.paymentClient = paymentClient;
        this.paymentMode = paymentMode;
        this.pricingClient = pricingClient;
        this.pricingToken = pricingToken;
        if (!Set.of("local", "remote").contains(paymentMode)) {
            throw new IllegalArgumentException("payment.mode must be local or remote");
        }
    }

    public record CreateResult(Booking booking, boolean replayed) {
    }

    public CreateResult create(BookingRequest request) {
        String key = request.idempotencyKey() == null || request.idempotencyKey().isBlank()
                ? UUID.randomUUID().toString()
                : request.idempotencyKey().trim();

        Booking existing = bookings.findByIdempotencyKey(key).orElse(null);
        if (existing != null) {
            return replay(existing, request);
        }

        String promoCode = normalizePromo(request.promoCode());
        if (promoCode != null && promoCode.length() > 50) {
            throw new IllegalArgumentException("The normalized promotion code is too long");
        }
        EventResponse event = eventClient.getById(request.eventId());
        if (request.unitPrice().compareTo(event.ticketPrice()) != 0) {
            throw new InvalidBookingStateException("The submitted price differs from the catalogue price");
        }
        if (request.unitPrice().multiply(BigDecimal.valueOf(request.quantity()))
                .compareTo(new BigDecimal("9999999999.99")) > 0) {
            throw new InvalidBookingStateException("The booking total exceeds the supported amount");
        }
        Instant now = Instant.now();
        Booking booking = bookings.save(new Booking(
                request.customerId(),
                request.eventId(),
                request.quantity(),
                request.unitPrice(),
                key,
                now,
                now.plus(holdDuration)));
        // A failed local transaction cannot orphan seats indefinitely: the remote hold expires.
        UUID holdId = booking.startSeatHold();
        eventClient.reserveHold(booking.getEventId(), holdId,
                new EventClient.Hold(booking.getQuantity(), booking.getExpiresAt(), booking.getUnitPrice()));
        if (promoCode != null) {
            resolvePromotion(booking, promoCode);
        }
        trace(booking, null, BookingStatus.PENDING_PAYMENT, "Booking created, seats held", now);
        return new CreateResult(booking, false);
    }

    private void resolvePromotion(Booking booking, String promoCode) {
        BigDecimal subtotal = booking.getTotalAmount();
        if (pricingToken.length() < 32) {
            if (!booking.isPromotionPending()) {
                booking.applyPricing(promoCode, subtotal);
            }
            return;
        }
        String bookingId = booking.getId().toString();
        PricingClient.Command command = new PricingClient.Command(
                "booking-" + bookingId, bookingId, promoCode, booking.getUnitPrice(), booking.getQuantity());
        try {
            PricingClient.Redemption result = redeemWithReplay(command);
            if (result != null && result.promoApplied() && result.total() != null
                    && result.total().signum() >= 0 && result.total().compareTo(subtotal) <= 0) {
                booking.applyPricing(promoCode, result.total());
            } else if (result != null && !result.promoApplied()) {
                booking.applyPricing(promoCode, subtotal);
            } else {
                booking.deferPricing(promoCode);
            }
        } catch (FeignException | NoFallbackAvailableException exception) {
            if (booking.isPromotionPending() || ambiguousPricingFailure(exception)) {
                booking.deferPricing(promoCode);
                LOG.warn("Pricing result pending for booking {}", bookingId);
            } else {
                LOG.warn("Pricing unavailable for booking {}; using catalogue price", bookingId);
                booking.applyPricing(promoCode, subtotal);
            }
        }
    }

    private PricingClient.Redemption redeemWithReplay(PricingClient.Command command) {
        try {
            return pricingClient.redeem(pricingToken, command);
        } catch (FeignException | NoFallbackAvailableException failure) {
            Throwable cause = failure instanceof NoFallbackAvailableException ? failure.getCause() : failure;
            if (!(cause instanceof feign.RetryableException || cause instanceof feign.codec.DecodeException
                    || cause instanceof java.util.concurrent.TimeoutException
                    || cause instanceof FeignException.FeignServerException)) {
                throw failure;
            }
            // Pricing can have committed before the HTTP response was lost. Replay the same command.
            try {
                return pricingClient.redeem(pricingToken, command);
            } catch (FeignException | NoFallbackAvailableException retryFailure) {
                if (ambiguousPricingFailure(failure)) {
                    throw failure;
                }
                throw retryFailure;
            }
        }
    }

    private static boolean ambiguousPricingFailure(Throwable failure) {
        Throwable cause = failure instanceof NoFallbackAvailableException ? failure.getCause() : failure;
        if (cause instanceof feign.RetryableException retryable) {
            return !(retryable.getCause() instanceof java.net.ConnectException
                    || retryable.getCause() instanceof java.net.UnknownHostException);
        }
        return cause instanceof java.util.concurrent.TimeoutException || cause instanceof feign.codec.DecodeException
                || (cause instanceof FeignException.FeignServerException server && server.status() != 503);
    }

    public Optional<CreateResult> replayConcurrentCreation(BookingRequest request) {
        return Optional.ofNullable(request.idempotencyKey()).map(String::trim)
                .filter(key -> !key.isEmpty()).flatMap(bookings::findByIdempotencyKey)
                .map(booking -> replay(booking, request));
    }

    private CreateResult replay(Booking existing, BookingRequest request) {
        if (!samePayload(existing, request)) {
            throw new IdempotencyConflictException("Idempotency key already used with a different booking");
        }
        if (existing.isPromotionPending()) {
            existing = mutableBooking(existing.getId());
            if (existing.isPromotionPending() && existing.isPending() && Instant.now().isBefore(existing.getExpiresAt())) {
                resolvePromotion(existing, existing.getPromoCode());
            }
        }
        return new CreateResult(existing, true);
    }

    @Transactional(readOnly = true)
    public Booking get(Long id) {
        return bookings.findById(id).orElseThrow(() -> new BookingNotFoundException(id));
    }

    /** Without a customer id the whole ledger is returned, which is handy for demos. */
    @Transactional(readOnly = true)
    public List<Booking> list(Long customerId) {
        return customerId == null
                ? bookings.findAllByOrderByCreatedAtDesc()
                : bookings.findByCustomerIdOrderByCreatedAtDesc(customerId);
    }

    @Transactional(readOnly = true)
    public List<TransitionResponse> history(Long id) {
        get(id);
        return transitions.findByBookingIdOrderByAtAsc(id).stream()
                .map(TransitionResponse::from)
                .toList();
    }

    /**
     * Consumes the result of the simulated payment (RF-05). {@code UNAVAILABLE} leaves the
     * booking pending on purpose: the call can be retried without creating a second hold.
     */
    public Booking pay(Long id, PaymentRequest request) {
        PaymentOutcome outcome = parseOutcome(request);
        Booking booking = mutableBooking(id);
        if (booking.isPromotionPending() && booking.isPending() && Instant.now().isBefore(booking.getExpiresAt())) {
            resolvePromotion(booking, booking.getPromoCode());
            if (booking.isPromotionPending()) {
                return booking;
            }
        }
        if (paymentMode.equals("remote") && (booking.getStatus() == BookingStatus.CONFIRMED
                || booking.getStatus() == BookingStatus.PAYMENT_FAILED)) {
            return booking;
        }
        if (!booking.isPending()) {
            throw new InvalidBookingStateException(
                    "Only a booking awaiting payment can be paid, " + id + " is " + booking.getStatus());
        }

        Instant now = Instant.now();
        if ((booking.getSeatHoldId() != null || paymentMode.equals("remote"))
                && !now.isBefore(booking.getExpiresAt())) {
            throw new InvalidBookingStateException("Booking " + id + " has expired");
        }
        boolean freePromoBooking = booking.getTotalAmount().signum() == 0 && booking.getPromoCode() != null;
        if (booking.getTotalAmount().signum() <= 0 && !freePromoBooking) {
            throw new InvalidBookingStateException("This legacy booking has no payable amount");
        }
        if (freePromoBooking) {
            outcome = PaymentOutcome.APPROVED;
        }
        if (booking.getSeatHoldId() != null && outcome != PaymentOutcome.UNAVAILABLE) {
            // Prevent the catalogue sweep from returning the seats while payment is in flight.
            eventClient.pinHold(booking.getEventId(), booking.getSeatHoldId());
        }
        if (paymentMode.equals("remote") && !freePromoBooking) {
            outcome = requestRemotePayment(paymentCommand(id, booking, outcome));
            now = Instant.now();
        }
        return applyPaymentOutcome(booking, outcome, now);
    }

    private PaymentClient.Command paymentCommand(Long id, Booking booking, PaymentOutcome outcome) {
        String key = "booking-" + id + "-" + booking.getIdempotencyKey()
                + (outcome == PaymentOutcome.UNAVAILABLE ? "-unavailable" : "");
        return new PaymentClient.Command(id, booking.getCustomerId(), booking.getTotalAmount(), key, outcome);
    }

    private Booking applyPaymentOutcome(Booking booking, PaymentOutcome outcome, Instant now) {
        switch (outcome) {
            case APPROVED -> {
                transition(booking, BookingStatus.CONFIRMED, "Payment approved", now);
                booking.confirm(now);
            }
            case DECLINED -> {
                transition(booking, BookingStatus.PAYMENT_FAILED, "Payment declined by the provider", now);
                booking.fail("Payment declined by the provider", now);
                booking.requestSeatRelease();
            }
            case UNAVAILABLE -> {
                return booking;
            }
        }
        return bookings.save(booking);
    }

    private PaymentOutcome requestRemotePayment(PaymentClient.Command command) {
        try {
            return Objects.requireNonNull(paymentClient.create(command).status());
        } catch (FeignException.Conflict exception) {
            throw new IdempotencyConflictException("Payment already requested with a different outcome");
        } catch (NoFallbackAvailableException exception) {
            if (exception.getCause() instanceof FeignException.Conflict) {
                throw new IdempotencyConflictException("Payment already requested with a different outcome");
            }
            throw exception;
        }
    }

    public Booking cancel(Long id, String reason) {
        Booking booking = mutableBooking(id);
        if (booking.isPending()) {
            reconcilePayment(id, booking, Instant.now());
        }
        Instant now = Instant.now();
        transition(booking, BookingStatus.CANCELLED, reason, now);
        booking.cancel(reason, now);
        booking.requestSeatRelease();
        return bookings.save(booking);
    }

    /** A hold that outlived its deadline is expired and its seats are given back. */
    public Booking expire(Long id) {
        Booking booking = mutableBooking(id);
        requirePending(booking);
        if (booking.getExpiresAt().isAfter(Instant.now())) {
            throw new InvalidBookingStateException(
                    "Booking " + id + " is still held until " + booking.getExpiresAt());
        }
        return expireOrReconcile(id, booking, Instant.now());
    }

    private Booking expireOrReconcile(Long id, Booking booking, Instant now) {
        if (reconcilePayment(id, booking, now)) {
            return booking;
        }
        transition(booking, BookingStatus.EXPIRED, "Payment hold elapsed", now);
        booking.expire(now);
        booking.requestSeatRelease();
        return bookings.save(booking);
    }

    private boolean reconcilePayment(Long id, Booking booking, Instant now) {
        if (!paymentMode.equals("remote") || booking.isPromotionPending() || booking.getTotalAmount().signum() == 0) {
            return false;
        }
        // Taking the same unique key prevents a delayed command from creating a payment after release.
        PaymentOutcome outcome = Objects.requireNonNull(
                paymentClient.closeAttempt(paymentCommand(id, booking, null)).status());
        if (outcome == PaymentOutcome.UNAVAILABLE) {
            return false;
        }
        applyPaymentOutcome(booking, outcome, now);
        return true;
    }

    /** Sweeps every overdue hold; called on a fixed delay so demo data stays consistent. */
    @Scheduled(fixedDelayString = "${ticketflow.booking.sweep-interval:60000}")
    @Transactional
    public int expireOverdue() {
        Instant now = Instant.now();
        int expired = 0;
        for (Long id : bookings.findOverdueIds(BookingStatus.PENDING_PAYMENT, now)) {
            Booking booking = mutableBooking(id);
            if (!booking.isPending()) {
                continue;
            }
            try {
                if (expireOrReconcile(id, booking, now).getStatus() == BookingStatus.EXPIRED) {
                    expired++;
                }
            } catch (FeignException | NoFallbackAvailableException exception) {
                LOG.warn("Payment reconciliation remains pending for booking {}", id);
            }
        }
        return expired;
    }

    private Booking mutableBooking(Long id) {
        return bookings.findLockedById(id).orElseThrow(() -> new BookingNotFoundException(id));
    }


    private void requirePending(Booking booking) {
        if (!booking.isPending()) {
            throw new InvalidBookingStateException(
                    "Booking " + booking.getId() + " is " + booking.getStatus() + ", not awaiting payment");
        }
    }

    private void transition(Booking booking, BookingStatus target, String reason, Instant at) {
        BookingStatus from = booking.getStatus();
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(target)) {
            throw new InvalidBookingStateException(
                    "Booking " + booking.getId() + " cannot move from " + from + " to " + target);
        }
        trace(booking, from, target, reason, at);
    }

    private void trace(Booking booking, BookingStatus from, BookingStatus to, String reason, Instant at) {
        transitions.save(new BookingTransition(booking.getId(), from, to, reason, at));
    }

    private static PaymentOutcome parseOutcome(PaymentRequest request) {
        try {
            return PaymentOutcome.valueOf(request.outcome().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unknown payment outcome '" + request.outcome() + "': expected APPROVED, DECLINED or UNAVAILABLE");
        }
    }

    private static boolean samePayload(Booking existing, BookingRequest request) {
        return existing.getEventId().equals(request.eventId())
                && existing.getCustomerId().equals(request.customerId())
                && existing.getQuantity() == request.quantity()
                && Objects.equals(existing.getPromoCode(), normalizePromo(request.promoCode()))
                && existing.getUnitPrice().compareTo(request.unitPrice()) == 0;
    }

    private static String normalizePromo(String promoCode) {
        return promoCode == null || promoCode.isBlank() ? null : promoCode.trim().toUpperCase(Locale.ROOT);
    }
}
