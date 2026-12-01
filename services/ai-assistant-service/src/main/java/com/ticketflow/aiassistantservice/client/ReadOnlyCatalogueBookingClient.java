package com.ticketflow.aiassistantservice.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketflow.aiassistantservice.dto.BookingSummary;
import com.ticketflow.aiassistantservice.dto.EventPageResponse;
import com.ticketflow.aiassistantservice.dto.EventSummary;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

@Component
public class ReadOnlyCatalogueBookingClient {

    private static final Logger log = LoggerFactory.getLogger(ReadOnlyCatalogueBookingClient.class);

    private final RestClient loadBalancedRestClient;
    private final ObjectMapper objectMapper;
    private final String eventBaseUrlOverride;
    private final String bookingBaseUrlOverride;
    private final boolean bookingLookupEnabled;

    public ReadOnlyCatalogueBookingClient(
            @LoadBalanced RestClient.Builder loadBalancedRestClientBuilder,
            ObjectMapper objectMapper,
            @Value("${assistant.services.event-base-url:}") String eventBaseUrlOverride,
            @Value("${assistant.services.booking-base-url:}") String bookingBaseUrlOverride,
            @Value("${assistant.booking-lookup.enabled:false}") boolean bookingLookupEnabled
    ) {
        this.loadBalancedRestClient = loadBalancedRestClientBuilder.build();
        this.objectMapper = objectMapper;
        this.eventBaseUrlOverride = eventBaseUrlOverride != null ? eventBaseUrlOverride.trim() : "";
        this.bookingBaseUrlOverride = bookingBaseUrlOverride != null ? bookingBaseUrlOverride.trim() : "";
        this.bookingLookupEnabled = bookingLookupEnabled;
    }

    public List<EventSummary> searchEvents() {
        return fetchEventsPage(0, 20).content();
    }

    public EventPageResponse fetchEventsPage(int page, int size) {
        String baseUrl = eventBaseUrlOverride.isEmpty() ? "http://event-service" : eventBaseUrlOverride;
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, size);
        try {
            String rawBody = loadBalancedRestClient
                    .get()
                    .uri(uriBuilder -> uriBuilder
                            .scheme(extractScheme(baseUrl))
                            .host(extractHost(baseUrl))
                            .port(extractPort(baseUrl))
                            .path(extractPath(baseUrl) + "/api/events")
                            .queryParam("page", safePage)
                            .queryParam("size", safeSize)
                            .build())
                    .retrieve()
                    .body(String.class);

            if (rawBody == null || rawBody.isBlank()) {
                return emptyPage(safePage, safeSize);
            }

            JsonNode root = objectMapper.readTree(rawBody);
            if (root.isArray()) {
                List<EventSummary> items = new ArrayList<>();
                for (JsonNode item : root) {
                    items.add(objectMapper.treeToValue(item, EventSummary.class));
                }
                return new EventPageResponse(items, 0, items.size(), items.size(), items.isEmpty() ? 0 : 1, true);
            }

            JsonNode contentNode = root.get("content");
            List<EventSummary> content = new ArrayList<>();
            if (contentNode != null && contentNode.isArray()) {
                for (JsonNode item : contentNode) {
                    content.add(objectMapper.treeToValue(item, EventSummary.class));
                }
            }

            int number = root.path("page").asInt(safePage);
            int pageSize = root.path("size").asInt(safeSize);
            long totalElements = root.path("totalElements").asLong(content.size());
            int totalPages = root.path("totalPages").asInt(content.isEmpty() ? 0 : 1);
            boolean last = totalPages == 0 || number >= totalPages - 1;

            return new EventPageResponse(content, number, pageSize, totalElements, totalPages, last);
        } catch (Exception ex) {
            log.warn("Unable to read paged events from event-service: {}", ex.getMessage());
            return emptyPage(safePage, safeSize);
        }
    }

    /**
     * Consultation d'une réservation désactivée tant que l'identité du demandeur
     * et la propriété de la réservation ne sont pas vérifiées côté serveur.
     */
    public Optional<BookingSummary> findBookingById(Long bookingId) {
        if (!bookingLookupEnabled) {
            log.debug("Booking lookup is disabled until requester identity and booking ownership are verified.");
            return Optional.empty();
        }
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
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (RestClientException ex) {
            throw new IllegalStateException("Booking service unavailable", ex);
        }
    }

    private EventPageResponse emptyPage(int page, int size) {
        return new EventPageResponse(Collections.emptyList(), page, size, 0L, 0, true);
    }

    private String extractScheme(String url) {
        int idx = url.indexOf("://");
        return idx > 0 ? url.substring(0, idx) : "http";
    }

    private String extractHost(String url) {
        String withoutScheme = url.contains("://") ? url.substring(url.indexOf("://") + 3) : url;
        int slashIdx = withoutScheme.indexOf('/');
        String hostPort = slashIdx >= 0 ? withoutScheme.substring(0, slashIdx) : withoutScheme;
        int colonIdx = hostPort.indexOf(':');
        return colonIdx >= 0 ? hostPort.substring(0, colonIdx) : hostPort;
    }

    private int extractPort(String url) {
        String withoutScheme = url.contains("://") ? url.substring(url.indexOf("://") + 3) : url;
        int slashIdx = withoutScheme.indexOf('/');
        String hostPort = slashIdx >= 0 ? withoutScheme.substring(0, slashIdx) : withoutScheme;
        int colonIdx = hostPort.indexOf(':');
        if (colonIdx < 0) {
            return -1;
        }
        try {
            return Integer.parseInt(hostPort.substring(colonIdx + 1));
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private String extractPath(String url) {
        String withoutScheme = url.contains("://") ? url.substring(url.indexOf("://") + 3) : url;
        int slashIdx = withoutScheme.indexOf('/');
        if (slashIdx < 0) {
            return "";
        }
        String path = withoutScheme.substring(slashIdx);
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    @Configuration
    public static class ClientTimeoutsConfig {

        @Bean
        @Primary
        public RestClient.Builder directRestClientBuilder() {
            // Eureka contacts its registry directly, before service discovery is available.
            return RestClient.builder();
        }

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
