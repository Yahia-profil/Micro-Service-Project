package com.ticketflow.ticketservice.service;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/**
 * Ticket codes such as {@code TKT-7KQ2-M9XD-4HPA}: 60 random bits from {@link SecureRandom}, so a code
 * cannot be guessed from another one (FR-011) and carries no personal data. Crockford base32 alphabet
 * (no I, L, O, U: easy to read aloud at the entrance).
 */
@Component
public class TicketCodeGenerator {

    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int GROUPS = 3;
    private static final int GROUP_LENGTH = 4;

    private final SecureRandom random = new SecureRandom();

    public String next() {
        StringBuilder code = new StringBuilder("TKT");
        for (int g = 0; g < GROUPS; g++) {
            code.append('-');
            for (int i = 0; i < GROUP_LENGTH; i++) {
                code.append(ALPHABET[random.nextInt(ALPHABET.length)]);
            }
        }
        return code.toString();
    }
}
