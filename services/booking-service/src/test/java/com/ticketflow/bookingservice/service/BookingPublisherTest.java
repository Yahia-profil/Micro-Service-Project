package com.ticketflow.bookingservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.bookingservice.entities.Booking;
import com.ticketflow.bookingservice.entities.BookingStatus;
import com.ticketflow.bookingservice.entities.BookingTransition;
import com.ticketflow.bookingservice.repos.BookingRepo;
import com.ticketflow.bookingservice.repos.BookingTransitionRepo;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

class BookingPublisherTest {
    @Test
    @SuppressWarnings("unchecked")
    void retryKeepsTheDomainEventIdAndDoesNotResendTheAcknowledgedSnapshot() {
        BookingTransitionRepo transitions = mock(BookingTransitionRepo.class);
        BookingRepo bookings = mock(BookingRepo.class);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        Booking booking = mock(Booking.class);
        when(booking.getId()).thenReturn(7L);
        when(booking.getCustomerId()).thenReturn(42L);
        when(booking.getEventId()).thenReturn(9L);
        when(booking.getQuantity()).thenReturn(1);
        when(booking.getTotalAmount()).thenReturn(new java.math.BigDecimal("80.00"));
        var transition = new BookingTransition(7L, BookingStatus.PENDING_PAYMENT, BookingStatus.CONFIRMED,
                "Payment approved", Instant.parse("2026-12-01T12:00:00Z"));
        when(transitions.findPendingPublications(any(), any())).thenReturn(List.of(transition));
        when(bookings.findById(7L)).thenReturn(Optional.of(booking));
        when(kafka.send(eq("ticketflow.booking.status"), eq("7"), any()))
                .thenReturn(CompletableFuture.completedFuture(null));
        when(kafka.send(eq("ticketflow.booking.confirmed"), eq("7"), any()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")),
                        CompletableFuture.completedFuture(null));
        JsonMapper json = new JsonMapper();
        BookingPublisher publisher = new BookingPublisher(transitions, bookings, kafka, json);

        publisher.publish();
        assertThat(transition.isSnapshotPublished()).isTrue();
        assertThat(transition.isPublished()).isFalse();
        publisher.publish();
        assertThat(transition.isPublished()).isTrue();

        ArgumentCaptor<String> snapshot = ArgumentCaptor.forClass(String.class);
        verify(kafka).send(eq("ticketflow.booking.status"), eq("7"), snapshot.capture());
        assertThat(json.readTree(snapshot.getValue()).path("status").asString()).isEqualTo("CONFIRMED");
        ArgumentCaptor<String> event = ArgumentCaptor.forClass(String.class);
        verify(kafka, times(2)).send(eq("ticketflow.booking.confirmed"), eq("7"), event.capture());
        assertThat(event.getAllValues()).allSatisfy(message ->
                assertThat(json.readTree(message).path("eventId").asString())
                        .isEqualTo(transition.getEventId().toString()));
    }
}
