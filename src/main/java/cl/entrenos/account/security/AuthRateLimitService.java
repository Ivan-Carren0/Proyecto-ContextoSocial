package cl.entrenos.account.security;

import cl.entrenos.account.service.EmailAddressNormalizer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@Service
public class AuthRateLimitService {

    private final JdbcTemplate jdbcTemplate;
    private final AuthRateLimitProperties properties;
    private final Clock clock;

    public AuthRateLimitService(
            JdbcTemplate jdbcTemplate,
            AuthRateLimitProperties properties,
            Clock clock) {

        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public boolean allowLoginAttempt(
            String email, String clientAddress) {

        List<String> keys = new ArrayList<>();

        String normalizedEmail =
                EmailAddressNormalizer.normalize(email);

        if (!normalizedEmail.isBlank()
                && normalizedEmail.length() <= 254) {

            keys.add(hash("login:email:" + normalizedEmail));
        }

        keys.add(hash("login:address:" + safeAddress(clientAddress)));

        return consume(keys);
    }

    @Transactional
    public boolean allowPasswordResetRequest(
            String email, String clientAddress) {

        String normalizedEmail =
                EmailAddressNormalizer.normalize(email);

        List<String> keys = new ArrayList<>();

        if (!normalizedEmail.isBlank()
                && normalizedEmail.length() <= 254) {

            keys.add(hash("reset:email:" + normalizedEmail));
        }

        keys.add(hash("reset:address:" + safeAddress(clientAddress)));

        return consume(keys);
    }

    @Transactional
    public boolean allowTrustInvitationRequest(UUID ownerId) {

        return ownerId != null
                && consume(List.of(
                hash("trust:owner:" + ownerId)));
    }

    @Transactional
    public boolean allowEmergencyAlertRequest(UUID ownerId) {
        return ownerId != null
                && consume(List.of(hash("emergency:owner:" + ownerId)));
    }

    @Transactional
    public boolean allowEmergencyAlertResponse(UUID recipientId) {
        return recipientId != null
                && consume(List.of(hash("emergency:response:" + recipientId)));
    }

    @Transactional
    public void clearSuccessfulLogin(String email) {

        String normalizedEmail =
                EmailAddressNormalizer.normalize(email);

        if (!normalizedEmail.isBlank()
                && normalizedEmail.length() <= 254) {

            jdbcTemplate.update(
                    "DELETE FROM auth_rate_limit WHERE bucket_hash = ?",
                    hash("login:email:" + normalizedEmail));
        }
    }

    private boolean consume(List<String> keys) {

        jdbcTemplate.queryForObject(
                "SELECT lock_key FROM auth_rate_limit_guard "
                        + "WHERE lock_key = 'GLOBAL' FOR UPDATE",
                String.class);

        OffsetDateTime now = OffsetDateTime.now(clock);

        List<BucketState> states = keys.stream()
                .map(key -> readState(key, now))
                .toList();

        if (states.stream().anyMatch(state ->
                state.activeWindow()
                        && state.attempts() >= properties.getMaxAttempts())) {

            return false;
        }

        for (BucketState state : states) {

            if (!state.exists() || !state.activeWindow()) {

                if (state.exists()) {

                    jdbcTemplate.update(
                            "UPDATE auth_rate_limit "
                                    + "SET window_started_at = ?, attempts = 1 "
                                    + "WHERE bucket_hash = ?",
                            now, state.key());

                } else {

                    jdbcTemplate.update(
                            "INSERT INTO auth_rate_limit "
                                    + "(bucket_hash, window_started_at, attempts) "
                                    + "VALUES (?, ?, 1)",
                            state.key(), now);
                }

            } else {

                jdbcTemplate.update(
                        "UPDATE auth_rate_limit "
                                + "SET attempts = attempts + 1 "
                                + "WHERE bucket_hash = ?",
                        state.key());
            }
        }

        return true;
    }

    private BucketState readState(
            String key, OffsetDateTime now) {

        List<BucketState> results = jdbcTemplate.query(
                "SELECT window_started_at, attempts "
                        + "FROM auth_rate_limit WHERE bucket_hash = ?",
                (resultSet, rowNumber) -> {

                    OffsetDateTime startedAt =
                            resultSet.getObject(
                                    "window_started_at",
                                    OffsetDateTime.class);

                    return new BucketState(
                            key,
                            true,
                            resultSet.getInt("attempts"),
                            startedAt.plus(properties.getWindow())
                                    .isAfter(now));
                },
                key);

        return results.isEmpty()
                ? new BucketState(key, false, 0, false)
                : results.getFirst();
    }

    private String hash(String value) {

        try {

            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(new SecretKeySpec(
                    properties.getHashKey()
                            .getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"));

            return HexFormat.of().formatHex(
                    mac.doFinal(
                            value.getBytes(StandardCharsets.UTF_8)));

        } catch (GeneralSecurityException exception) {

            throw new IllegalStateException(
                    "HmacSHA256 no está disponible.", exception);
        }
    }

    private static String safeAddress(String value) {

        return value == null || value.isBlank()
                ? "unknown"
                : value.strip().substring(
                0, Math.min(value.strip().length(), 128));
    }

    private record BucketState(
            String key,
            boolean exists,
            int attempts,
            boolean activeWindow) {
    }
}
