package com.ticketflow.aiassistantservice.client;

import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class ReadOnlyCatalogueBookingClient {

    private static final Logger log = LoggerFactory.getLogger(ReadOnlyCatalogueBookingClient.class);

    private final RestClient loadBalancedRestClient;
    private final String eventBaseUrlOverride;
    private final String bookingBaseUrlOverride;

    public ReadOnlyCatalogueBookingClient(
            @LoadBalanced RestClient.Builder loadBalancedRestClientBuilder,
            @Value("${assistant.services.event-base-url:}") String eventBaseUrlOverride,
            @Value("${assistant.services.booking-base-url:}") String bookingBaseUrlOverride
    ) {
        this.loadBalancedRestClient = loadBalancedRestClientBuilder.build();
        this.eventBaseUrlOverride = eventBaseUrlOverride != null ? eventBaseUrlOverride.trim() : "";
        this.bookingBaseUrlOverride = bookingBaseUrlOverride != null ? bookingBaseUrlOverride.trim() : "";
    }

    public List<EventSummary> searchEvents() {
        String baseUrl = eventBaseUrlOverride.isEmpty() ? "http://event-service" : eventBaseUrlOverride;
        try {
            EventSummary[] events = loadBalancedRestClient
                    .get()
                    .uri(baseUrl + "/api/events")
                    .retrieve()
                    .body(EventSummary[].class);
            if (events == null) {
                return Collections.emptyList();
            }
            return Arrays.asList(events);
        } catch (Exception ex) {
            log.warn("Unable to read events from event-service: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    public Optional<BookingSummary> findBookingById(Long bookingId) {
        if (bookingId == null || bookingId <= 0) {
            return Optional.empty();
        }
        String baseUrl = bookingBaseUrlOverride.isEmpty() ? "http://booking-service" : bookingBaseUrlOverride;
        try {
            BookingSummary booking = loadBalancedRestClient
                    .get()
                    .uri(baseUrl + "/api/bookings/{id}", bookingId)
                    .retrieve()
                    .body(BookingSummary.class);
            return Optional.ofNullable(booking);
        } catch (Exception ex) {
            log.warn("Unable to read booking status from booking-service: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    @Configuration
    public static class ClientTimeoutsConfig {

        @Bean
        @LoadBalanced
        public RestClient.Builder loadBalancedRestClientBuilder(
                @Value("${assistant.client.connect-timeout-ms:1000}") int connectTimeoutMs,
                @Value("${assistant.client.read-timeout-ms:2000}") int readTimeoutMs
        ) {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
            factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
            return RestClient.builder().requestFactory(factory);
        }
    }
}