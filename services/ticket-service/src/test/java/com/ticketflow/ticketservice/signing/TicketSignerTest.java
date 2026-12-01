package com.ticketflow.ticketservice.signing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ticketflow.ticketservice.config.TicketSigningProperties;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class TicketSignerTest {

    private static final String SECRET = "test-only-hmac-key-not-a-real-secret-0123456789";
    private final TicketSigner signer = new TicketSigner(new TicketSigningProperties(SECRET));
    private final TicketPayload payload =
            new TicketPayload(42L, 7L, "TKT-7KQ2-M9XD-4HPA", Instant.parse("2026-11-15T12:00:00.123Z"));

    /**
     * Contract TF1, pinned on BOTH sides (the same constant is in checkin-service's TicketSignerTest).
     * Computed independently of Java: HMAC-SHA256 with openssl over "TF1." + base64url(content).
     * If this test fails, the format changed: checkin-service would reject every ticket.
     */
    static final String GOLDEN_QR = "TF1.NDJ8N3xUS1QtN0tRMi1NOVhELTRIUEF8MjAyNi0xMS0xNVQxMjowMDowMC4xMjNa"
            + ".wiotKlufeu13ZpyrX65YRUzrZw86DLBNY86Wwpm30Z8";

    @Test
    void theSignatureMatchesTheSharedContract() {
        assertThat(signer.sign(payload)).isEqualTo(GOLDEN_QR);
        assertThat(signer.verify(GOLDEN_QR)).isEqualTo(payload);
    }

    @Test
    void aSignedPayloadVerifiesAndGivesBackItsContent() {
        String qr = signer.sign(payload);

        assertThat(qr).startsWith("TF1.").matches("TF1\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
        assertThat(signer.verify(qr)).isEqualTo(payload);
    }

    @Test
    void theContentIsBookingEventCodeAndDateOnly() {
        String data = new String(Base64.getUrlDecoder().decode(signer.sign(payload).split("\\.")[1]),
                StandardCharsets.UTF_8);

        assertThat(data).isEqualTo("42|7|TKT-7KQ2-M9XD-4HPA|2026-11-15T12:00:00.123Z");
    }

    @Test
    void aModifiedContentIsRejected() {
        String[] parts = signer.sign(payload).split("\\.");
        String forged = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("43|7|TKT-7KQ2-M9XD-4HPA|2026-11-15T12:00:00.123Z".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> signer.verify(parts[0] + "." + forged + "." + parts[2]))
                .isInstanceOf(InvalidTicketSignatureException.class).hasMessage("Invalid ticket signature");
    }

    @Test
    void aTicketSignedWithAnotherKeyIsRejected() {
        TicketSigner other = new TicketSigner(new TicketSigningProperties("another-key-of-at-least-32-characters!!"));

        assertThatThrownBy(() -> signer.verify(other.sign(payload)))
                .isInstanceOf(InvalidTicketSignatureException.class);
    }

    @Test
    void malformedPayloadsAreRejected() {
        for (String bad : new String[] {null, "", "hello", "TF1.", "TF1.abc", "TF2.abc.def", "TF1.%%%.$$$"}) {
            assertThatThrownBy(() -> signer.verify(bad)).as(String.valueOf(bad))
                    .isInstanceOf(InvalidTicketSignatureException.class);
        }
    }

    @Test
    void refusesToStartWithoutAStrongEnoughSecret() {
        for (String weak : new String[] {null, "", "   ", "too-short"}) {
            assertThatThrownBy(() -> new TicketSigner(new TicketSigningProperties(weak)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("TICKET_HMAC_SECRET");
        }
    }
}
