package cl.entrenos.account.security;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.TokenHasher;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;

@Component
public class DatabaseSecurityContextRepository implements SecurityContextRepository {

    private static final String COOKIE_NAME = "ENTRENOS_AUTH";

    private static final String REQUEST_TOKEN_ATTRIBUTE =
            DatabaseSecurityContextRepository.class.getName() + ".token";

    private final JdbcTemplate jdbcTemplate;
    private final AccountRepository accountRepository;
    private final AccountUserDetailsService userDetailsService;
    private final Clock clock;
    private final Duration sessionTtl;
    private final boolean secureCookie;
    private final SecureRandom secureRandom = new SecureRandom();

    public DatabaseSecurityContextRepository(
            JdbcTemplate jdbcTemplate,
            AccountRepository accountRepository,
            AccountUserDetailsService userDetailsService,
            Clock clock,
            @Value("${entrenos.access.session-ttl:PT30M}") Duration sessionTtl,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie) {

        this.jdbcTemplate = jdbcTemplate;
        this.accountRepository = accountRepository;
        this.userDetailsService = userDetailsService;
        this.clock = clock;
        this.sessionTtl = sessionTtl;
        this.secureCookie = secureCookie;
    }

    @Override
    @SuppressWarnings("deprecation")
    public SecurityContext loadContext(
            HttpRequestResponseHolder requestResponseHolder) {

        HttpServletRequest request = requestResponseHolder.getRequest();
        String rawToken = readCookie(request);

        if (rawToken == null) {
            return SecurityContextHolder.createEmptyContext();
        }

        String sessionHash = TokenHasher.sha256(rawToken);
        OffsetDateTime now = OffsetDateTime.now(clock);

        jdbcTemplate.update(
                "DELETE FROM account_session WHERE expires_at <= ?", now
        );

        List<String> accounts = jdbcTemplate.query(
                "SELECT a.email_normalized FROM account_session s "
                        + "JOIN account a ON a.id = s.account_id "
                        + "WHERE s.session_hash = ? AND s.expires_at > ? "
                        + "AND a.status = 'ACTIVE' "
                        + "AND a.moderation_blocked = FALSE "
                        + "AND (a.email_verified = TRUE OR a.account_type = 'ORGANIZATION') "
                        + "AND a.admin_approved = TRUE",
                (resultSet, rowNumber) ->
                        resultSet.getString("email_normalized"),
                sessionHash, now
        );

        if (accounts.isEmpty()) {
            deleteSession(sessionHash);
            return SecurityContextHolder.createEmptyContext();
        }

        UserDetails userDetails;

        try {
            userDetails = userDetailsService
                    .loadUserByUsername(accounts.getFirst());

        } catch (UsernameNotFoundException exception) {

            deleteSession(sessionHash);
            return SecurityContextHolder.createEmptyContext();
        }

        OffsetDateTime refreshedExpiry = now.plus(sessionTtl);

        int refreshed = jdbcTemplate.update(
                "UPDATE account_session SET last_access_at = ?, expires_at = ? "
                        + "WHERE session_hash = ? AND expires_at > ?",
                now, refreshedExpiry, sessionHash, now
        );

        if (refreshed == 0) {
            return SecurityContextHolder.createEmptyContext();
        }

        SecurityContext context =
                SecurityContextHolder.createEmptyContext();

        context.setAuthentication(
                org.springframework.security.authentication
                        .UsernamePasswordAuthenticationToken
                        .authenticated(
                                userDetails,
                                null,
                                userDetails.getAuthorities()
                        )
        );

        return context;
    }

    @Override
    public void saveContext(
            SecurityContext context,
            HttpServletRequest request,
            HttpServletResponse response) {

        Authentication authentication = context.getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {

            clear(request, response);
            return;
        }

        Account account = findEligibleAccount(authentication.getName());

        if (account == null) {
            clear(request, response);
            return;
        }

        OffsetDateTime now = OffsetDateTime.now(clock);

        jdbcTemplate.update(
                "DELETE FROM account_session WHERE expires_at <= ?", now
        );

        String previousToken = readCookie(request);

        Object tokenAttribute =
                request.getAttribute(REQUEST_TOKEN_ATTRIBUTE);

        String rawToken = tokenAttribute instanceof String value
                ? value
                : generateToken();

        String sessionHash = TokenHasher.sha256(rawToken);

        if (previousToken != null
                && !TokenHasher.sha256(previousToken).equals(sessionHash)) {

            deleteSession(TokenHasher.sha256(previousToken));
        }

        int updated = jdbcTemplate.update(
                "UPDATE account_session SET account_id = ?, "
                        + "last_access_at = ?, expires_at = ? "
                        + "WHERE session_hash = ?",
                account.getId(), now, now.plus(sessionTtl), sessionHash
        );

        if (updated == 0) {

            jdbcTemplate.update(
                    "INSERT INTO account_session "
                            + "(session_hash, account_id, created_at, "
                            + "last_access_at, expires_at) "
                            + "VALUES (?, ?, ?, ?, ?)",
                    sessionHash,
                    account.getId(),
                    now,
                    now,
                    now.plus(sessionTtl)
            );
        }

        request.setAttribute(REQUEST_TOKEN_ATTRIBUTE, rawToken);

        writeCookie(response, rawToken, null);
    }

    @Override
    public boolean containsContext(HttpServletRequest request) {

        String rawToken = readCookie(request);

        if (rawToken == null) {
            return false;
        }

        OffsetDateTime now = OffsetDateTime.now(clock);

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM account_session s "
                        + "JOIN account a ON a.id = s.account_id "
                        + "WHERE s.session_hash = ? AND s.expires_at > ? "
                        + "AND a.status = 'ACTIVE' "
                        + "AND a.moderation_blocked = FALSE "
                        + "AND (a.email_verified = TRUE OR a.account_type = 'ORGANIZATION') "
                        + "AND a.admin_approved = TRUE",
                Integer.class,
                TokenHasher.sha256(rawToken),
                now
        );

        return count != null && count > 0;
    }

    public void clear(
            HttpServletRequest request,
            HttpServletResponse response) {

        String rawToken = readCookie(request);

        if (rawToken != null) {
            deleteSession(TokenHasher.sha256(rawToken));
        }

        writeCookie(response, "", Duration.ZERO);

        request.removeAttribute(REQUEST_TOKEN_ATTRIBUTE);
    }

    private Account findEligibleAccount(String email) {

        return accountRepository.findByEmailNormalized(email)
                .filter(Account::isEligibleForAccess)
                .orElse(null);
    }

    private void deleteSession(String sessionHash) {

        jdbcTemplate.update(
                "DELETE FROM account_session WHERE session_hash = ?",
                sessionHash
        );
    }

    private String generateToken() {

        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private static String readCookie(HttpServletRequest request) {

        Cookie[] cookies = request.getCookies();

        if (cookies == null) {
            return null;
        }

        for (Cookie cookie : cookies) {

            if (COOKIE_NAME.equals(cookie.getName())
                    && cookie.getValue() != null
                    && cookie.getValue().matches("[A-Za-z0-9_-]{40,64}")) {

                return cookie.getValue();
            }
        }

        return null;
    }

    private void writeCookie(
            HttpServletResponse response,
            String value,
            Duration maxAge) {

        ResponseCookie.ResponseCookieBuilder cookieBuilder =
                ResponseCookie.from(COOKIE_NAME, value)
                        .httpOnly(true)
                        .secure(secureCookie)
                        .sameSite("Lax")
                        .path("/");

        if (maxAge != null) {
            cookieBuilder.maxAge(maxAge);
        }

        ResponseCookie cookie = cookieBuilder.build();

        response.addHeader("Set-Cookie", cookie.toString());
    }
}
