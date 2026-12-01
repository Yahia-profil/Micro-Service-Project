package com.ticketflow.ticketservice.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TicketCodeGeneratorTest {

    private final TicketCodeGenerator generator = new TicketCodeGenerator();

    @Test
    void codesAreReadableAndCarryNoDigitsOfTheBooking() {
        assertThat(generator.next()).matches("TKT-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");
    }

    @Test
    void codesAreNotRepeated() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            seen.add(generator.next());
        }
        assertThat(seen).hasSize(10_000);
    }
}
