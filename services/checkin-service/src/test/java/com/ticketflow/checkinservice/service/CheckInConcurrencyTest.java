package com.ticketflow.checkinservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ticketflow.checkinservice.dto.CheckInRequest;
import com.ticketflow.checkinservice.events.CheckInEventPublisher;
import com.ticketflow.checkinservice.exceptions.AlreadyCheckedInException;
import com.ticketflow.checkinservice.repos.CheckInRepo;
import com.ticketflow.checkinservice.signing.TicketPayload;
import com.ticketflow.checkinservice.signing.TicketSigner;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** A screenshot of the same QR shown at several gates at the same time: only one person gets in. */
@SpringBootTest
class CheckInConcurrencyTest {

    private static final int GATES = 10;

    @Autowired
    CheckInService service;

    @Autowired
    CheckInRepo checkIns;

    @Autowired
    TicketSigner signer;

    @MockitoBean
    CheckInEventPublisher publisher;

    @Test
    void concurrentScansOfTheSameTicketAdmitOnce() throws Exception {
        String qr = signer.sign(new TicketPayload(900L, 7L, "TKT-RACE-RACE-RACE", Instant.now()));
        ExecutorService pool = Executors.newFixedThreadPool(GATES);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> scans = new ArrayList<>();
        for (int i = 0; i < GATES; i++) {
            String gate = "G" + i;
            scans.add(pool.submit(() -> {
                start.await();
                return service.admit(new CheckInRequest(qr, 7L, gate));
            }));
        }
        start.countDown();

        int admitted = 0;
        int refused = 0;
        for (Future<?> scan : scans) {
            try {
                scan.get();
                admitted++;
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(AlreadyCheckedInException.class);
                refused++;
            }
        }
        pool.shutdown();

        assertThat(admitted).isEqualTo(1);
        assertThat(refused).isEqualTo(GATES - 1);
        assertThat(checkIns.findByTicketCode("TKT-RACE-RACE-RACE")).isPresent();
        verify(publisher, times(1)).ticketCheckedIn(any());
    }
}
