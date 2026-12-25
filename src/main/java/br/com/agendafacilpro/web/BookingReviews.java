package br.com.agendafacilpro.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import br.com.agendafacilpro.service.InvalidRequestException;
import br.com.agendafacilpro.util.PhoneNormalizer;
import br.com.agendafacilpro.web.form.PublicBookingForm;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.util.WebUtils;

public final class BookingReviews {
    private static final String ATTRIBUTE = BookingReviews.class.getName();
    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] secret = randomBytes();
    private final LinkedHashMap<String, Review> active = new LinkedHashMap<>();

    private record Review(byte[] digest, Instant expires) {}

    private static byte[] randomBytes() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    public static String issue(HttpSession session, Long tenant, PublicBookingForm form, Instant now) {
        synchronized (WebUtils.getSessionMutex(session)) {
            BookingReviews state = (BookingReviews) session.getAttribute(ATTRIBUTE);
            if (state == null) {
                state = new BookingReviews();
                session.setAttribute(ATTRIBUTE, state);
            }
            state.active.values().removeIf(review -> !now.isBefore(review.expires()));
            if (state.active.size() >= 8) state.active.remove(state.active.keySet().iterator().next());
            String nonce = HexFormat.of().formatHex(randomBytes());
            state.active.put(nonce, new Review(state.sign(nonce, tenant, form), now.plusSeconds(1800)));
            return nonce;
        }
    }

    record Verified(String digest, String browser) {}

    static Verified verify(HttpSession session, String nonce, Long tenant, PublicBookingForm form, Instant now) {
        if (session != null && nonce != null && nonce.length() == 64) {
            synchronized (WebUtils.getSessionMutex(session)) {
                BookingReviews state = (BookingReviews) session.getAttribute(ATTRIBUTE);
                Review review = state == null ? null : state.active.get(nonce);
                if (review != null && now.isBefore(review.expires())
                        && MessageDigest.isEqual(review.digest(), state.sign(nonce, tenant, form))) {
                    return new Verified(HexFormat.of().formatHex(review.digest()),
                            HexFormat.of().formatHex(state.mac(List.of("booking-budget", tenant))));
                }
            }
        }
        throw new InvalidRequestException("Confira os dados e revise o pedido novamente antes de confirmar.");
    }

    private byte[] sign(String nonce, Long tenant, PublicBookingForm form) {
        return mac(List.of(nonce, tenant, form.serviceId(), form.professionalId(), form.date(),
                form.time(), form.customerName().trim(), PhoneNormalizer.digitsWithoutBrazilCountryCode(form.customerPhone()),
                Objects.toString(form.website(), "")));
    }

    private byte[] mac(List<?> fields) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            for (Object field : fields) {
                byte[] bytes = field.toString().getBytes(StandardCharsets.UTF_8);
                mac.update((byte) (bytes.length >>> 8));
                mac.update((byte) bytes.length);
                mac.update(bytes);
            }
            return mac.doFinal();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
