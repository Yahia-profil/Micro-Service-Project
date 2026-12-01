package com.ticketflow.bookingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.ticketflow.bookingservice.clients.EventClient;
import com.ticketflow.bookingservice.clients.PaymentClient;
import com.ticketflow.bookingservice.dto.PaymentRequest;
import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.entities.PaymentOutcome;
import com.ticketflow.bookingservice.exceptions.InvalidBookingStateException;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.repos.BookingTransitionRepo;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;

class RemoteBookingPaymentTest {
    private final BookingRepo bookings = mock(BookingRepo.class);
    private final BookingTransitionRepo transitions = mock(BookingTransitionRepo.class);
    private final PaymentClient payments = mock(PaymentClient.class);
    private final BookingService service =
            new BookingService(bookings, transitions, mock(EventClient.class), "PT15M", payments, "remote", null, "");

    @Test
    void usesBookingTotalAndDoesNotSendAnotherCommandOnReplay() {
        Booking booking = booking(Instant.now().plusSeconds(60));
        var request = new PaymentRequest("APPROVED");
        var command = new PaymentClient.Command(7L, 2L, new BigDecimal("45.00"),
                "booking-7-hold-key", PaymentOutcome.APPROVED);
        when(payments.create(command)).thenReturn(new PaymentClient.Result(PaymentOutcome.APPROVED));
        when(bookings.save(booking)).thenReturn(booking);

        assertThat(service.pay(7L, request).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(service.pay(7L, request).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        verify(payments).create(command);
        verify(transitions).save(any());
    }

    @Test
    void circuitFailureLeavesBookingPending() {
        Booking booking = booking(Instant.now().plusSeconds(60));
        when(payments.create(any())).thenThrow(new NoFallbackAvailableException("Payment circuit failed", null));

        assertThatThrownBy(() -> service.pay(7L, new PaymentRequest("APPROVED")))
                .isInstanceOf(NoFallbackAvailableException.class);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.PENDING_PAYMENT);
        verifyNoInteractions(transitions);
    }

    @Test
    void expiryRecoversACommittedPaymentWhoseResponseWasLost() {
        Booking booking = booking(Instant.now().minusSeconds(1));
        var command = new PaymentClient.Command(7L, 2L, new BigDecimal("45.00"),
                "booking-7-hold-key", null);
        when(payments.closeAttempt(command)).thenReturn(new PaymentClient.Result(PaymentOutcome.APPROVED));
        when(bookings.save(booking)).thenReturn(booking);

        assertThat(service.expire(7L).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        verify(payments).closeAttempt(command);
        verify(payments, never()).create(any());
    }

    @Test
    void expiryLeavesTheBookingPendingIfThePaymentStatusIsUnknown() {
        Booking booking = booking(Instant.now().minusSeconds(1));
        when(payments.closeAttempt(any()))
                .thenThrow(new NoFallbackAvailableException("Payment circuit failed", null));

        assertThatThrownBy(() -> service.expire(7L)).isInstanceOf(NoFallbackAvailableException.class);
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.PENDING_PAYMENT);
        verifyNoInteractions(transitions);
    }

    @Test
    void expiredHoldDoesNotCallPaymentProvider() {
        booking(Instant.now().minusSeconds(1));
        assertThatThrownBy(() -> service.pay(7L, new PaymentRequest("APPROVED")))
                .isInstanceOf(InvalidBookingStateException.class);
        verifyNoInteractions(payments);
    }

    private Booking booking(Instant expiresAt) {
        Booking booking = new Booking(2L, 3L, 3, new BigDecimal("15.00"),
                "hold-key", expiresAt.minusSeconds(900), expiresAt);
        when(bookings.findLockedById(7L)).thenReturn(Optional.of(booking));
        return booking;
    }
}
