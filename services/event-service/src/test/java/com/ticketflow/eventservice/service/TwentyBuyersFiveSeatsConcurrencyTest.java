package com.ticketflow.eventservice.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ticketflow.eventservice.dto.AvailabilityResponse;
import com.ticketflow.eventservice.dto.EventRequest;
import com.ticketflow.eventservice.dto.SeatRequest;
import com.ticketflow.eventservice.entities.Event;
import com.ticketflow.eventservice.exceptions.CapacityUnavailableException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Concurrency criterion of docs/equipe/karim-mekouar.md (section 5) for the "no oversell" acceptance test of
 * docs/CAHIER_DES_CHARGES.md: 20 buyers try to take one seat
 * of an event with capacity 5 AT THE SAME TIME (one thread each, released together) -> exactly 5 succeed,
 * 15 are refused, zero oversell. Repeated to give a race a real chance to show up.
 */
@SpringBootTest(properties = {
    "spring.config.import=optional:configserver:http://localhost:8888",
    "spring.cloud.config.enabled=false",
    "eureka.client.enabled=false",
    "server.port=0",
    "management.endpoints.web.exposure.include=health,info"
})
class TwentyBuyersFiveSeatsConcurrencyTest {

    private static final int CAPACITY = 5;
    private static final int BUYERS = 20;

    @Autowired
    EventService service;

    @RepeatedTest(5)
    void exactlyFiveOfTwentySimultaneousBuyersGetASeat() throws Exception {
        Event event = service.create(new EventRequest(
                "Twenty buyers", null, "CONCERT", "Arena", "Rabat",
                Instant.now().plus(1, ChronoUnit.DAYS),
                Instant.now().plus(2, ChronoUnit.DAYS),
                CAPACITY, new BigDecimal("100.00")));
        service.publish(event.getId());

        ExecutorService pool = Executors.newFixedThreadPool(BUYERS);
        CountDownLatch ready = new CountDownLatch(BUYERS);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger refused = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < BUYERS; i++) {
                String idempotencyKey = "buyer-" + event.getId() + "-" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        service.reserve(event.getId(), new SeatRequest(1, idempotencyKey));
                        succeeded.incrementAndGet();
                    } catch (CapacityUnavailableException ex) {
                        refused.incrementAndGet();
                    }
                    return null;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue(); // all 20 threads are waiting
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS); // rethrows any unexpected exception
            }
        } finally {
            pool.shutdownNow();
        }

        AvailabilityResponse availability = service.availability(event.getId());

        assertThat(succeeded.get()).isEqualTo(CAPACITY);
        assertThat(refused.get()).isEqualTo(BUYERS - CAPACITY);
        assertThat(availability.reservedCapacity()).isEqualTo(CAPACITY);
        assertThat(availability.availableCapacity()).isZero();
    }
}
