package com.ticketflow.aiassistantservice.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {
        "assistant.booking-lookup.enabled=true",
        "spring.cloud.openfeign.circuitbreaker.enabled=true",
        "resilience4j.circuitbreaker.configs.default.minimum-number-of-calls=2",
        "resilience4j.circuitbreaker.configs.default.sliding-window-size=2",
        "resilience4j.circuitbreaker.instances.BookingLookupClientbyIdlong.ignore-exceptions=feign.FeignException$NotFound"
})
class AssistantFeignTest {
    private static final AtomicInteger catalogueCalls = new AtomicInteger();
    private static final HttpServer backend = startBackend();

    @Autowired
    ReadOnlyCatalogueBookingClient client;

    @DynamicPropertySource
    static void configureBackends(DynamicPropertyRegistry registry) {
        registry.add("assistant.services.event-base-url", AssistantFeignTest::backendUrl);
        registry.add("assistant.services.booking-base-url", AssistantFeignTest::backendUrl);
    }

    @AfterAll
    static void stopBackend() {
        backend.stop(0);
    }

    @Test
    void repeatedCatalogueErrorsOpenTheCircuit() {
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> client.fetchEventsPage(0, 20))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Event service unavailable");
        }
        assertThat(catalogueCalls.get()).isEqualTo(2);
    }

    @Test
    void missingBookingsDoNotOpenTheCircuit() {
        assertThat(client.findBookingById(8L)).isEmpty();
        assertThat(client.findBookingById(9L)).isEmpty();
        assertThat(client.findBookingById(7L)).hasValueSatisfying(booking ->
                assertThat(booking.customerId()).isEqualTo(42));
    }

    private static HttpServer startBackend() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/events", exchange -> {
                catalogueCalls.incrementAndGet();
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
            });
            server.createContext("/api/bookings", exchange -> {
                if (!exchange.getRequestURI().getPath().equals("/api/bookings/7")) {
                    exchange.sendResponseHeaders(404, -1);
                } else {
                    byte[] body = """
                            {"id":7,"eventId":9,"customerId":42,"quantity":1,"status":"CONFIRMED"}
                            """.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static String backendUrl() {
        return "http://127.0.0.1:" + backend.getAddress().getPort();
    }
}
