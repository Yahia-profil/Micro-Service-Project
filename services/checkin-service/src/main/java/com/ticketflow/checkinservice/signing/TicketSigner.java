package com.ticketflow.checkinservice.signing;

import com.ticketflow.checkinservice.config.TicketSigningProperties;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * COPY of ticket-service's {@code signing/TicketSigner} (no shared module, on purpose): keep both files
 * identical apart from the package. checkin-service only calls {@link #verify}; {@link #sign} is kept so
 * the copy stays a plain diff of the original and the tests can mint tickets. The format is a contract:
 *
 * <pre>
 *   TF1.&lt;base64url(bookingId|eventId|ticketCode|issuedAt)&gt;.&lt;base64url(HMAC-SHA256(key, "TF1." + part 2))&gt;
 * </pre>
 *
 * base64url without padding; issuedAt in ISO-8601 UTC ({@link Instant#toString()}); the version prefix
 * "TF1" is signed too, so a future format cannot be confused with this one.
 */
@Component
public class TicketSigner {

    public static final String VERSION = "TF1";
    private static final String ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_LENGTH = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final SecretKeySpec key;

    public TicketSigner(TicketSigningProperties properties) {
        String secret = properties.hmacSecret();
        if (secret == null || secret.isBlank() || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException("ticketflow.ticket.hmac-secret must be set (TICKET_HMAC_SECRET) "
                    + "and contain at least " + MIN_SECRET_LENGTH + " characters");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String sign(TicketPayload payload) {
        String data = String.join("|", payload.bookingId().toString(), payload.eventId().toString(),
                payload.ticketCode(), payload.issuedAt().toString());
        String body = VERSION + "." + ENCODER.encodeToString(data.getBytes(StandardCharsets.UTF_8));
        return body + "." + ENCODER.encodeToString(hmac(body));
    }

    /** Returns the content of a qrPayload whose signature is valid, otherwise throws. */
    public TicketPayload verify(String qrPayload) {
        if (qrPayload == null) {
            throw new InvalidTicketSignatureException("Missing qrPayload");
        }
        int lastDot = qrPayload.lastIndexOf('.');
        if (!qrPayload.startsWith(VERSION + ".") || lastDot <= VERSION.length()) {
            throw new InvalidTicketSignatureException("Unknown qrPayload format");
        }
        String body = qrPayload.substring(0, lastDot);
        byte[] signature;
        String data;
        try {
            signature = DECODER.decode(qrPayload.substring(lastDot + 1));
            data = new String(DECODER.decode(body.substring(VERSION.length() + 1)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new InvalidTicketSignatureException("qrPayload is not valid base64url");
        }
        // Constant-time comparison: no timing hint about how many bytes matched.
        if (!MessageDigest.isEqual(hmac(body), signature)) {
            throw new InvalidTicketSignatureException("Invalid ticket signature");
        }
        String[] fields = data.split("\\|", -1);
        if (fields.length != 4) {
            throw new InvalidTicketSignatureException("Unexpected qrPayload content");
        }
        try {
            return new TicketPayload(Long.valueOf(fields[0]), Long.valueOf(fields[1]), fields[2],
                    Instant.parse(fields[3]));
        } catch (NumberFormatException | DateTimeParseException e) {
            throw new InvalidTicketSignatureException("Unexpected qrPayload content");
        }
    }

    private byte[] hmac(String body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
