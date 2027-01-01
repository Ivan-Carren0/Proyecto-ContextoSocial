package cl.entrenos.account;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountToken;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TokenPurpose;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AccountTokenRepository;
import cl.entrenos.account.security.AccountUserDetailsService;
import cl.entrenos.account.security.AuthRateLimitService;
import cl.entrenos.account.service.InvalidPasswordResetTokenException;
import cl.entrenos.account.service.PasswordResetService;
import cl.entrenos.account.service.TokenHasher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import jakarta.servlet.http.Cookie;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountAccessAndPasswordResetTest {

    @TestConfiguration
    static class FixedClockConfiguration {

        @Bean
        @Primary
        Clock fixedTestClock() {
            return Clock.fixed(Instant.parse("2026-12-31T12:00:00.000000500Z"), ZoneOffset.UTC);
        }
    }

    private static final Pattern TOKEN_PATTERN = Pattern.compile("restablecer-contrasena\\?token=([A-Za-z0-9_-]+)");
    private static final String OLD_PASSWORD = "clave-anterior-segura";

    @Autowired private Clock clock;
    @Autowired private AccountRepository accountRepository;
    @Autowired private AccountTokenRepository tokenRepository;
    @Autowired private PasswordResetService passwordResetService;
    @Autowired private AuthRateLimitService rateLimitService;
    @Autowired private AccountUserDetailsService userDetailsService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private DataSource dataSource;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void clearAccessData() {
        jdbcTemplate.update("delete from auth_rate_limit");
        jdbcTemplate.update("delete from admin_account_review");
        jdbcTemplate.update("delete from account_token");
        jdbcTemplate.update("delete from person_profile_interest");
        jdbcTemplate.update("delete from person_profile");
        jdbcTemplate.update("delete from account");
    }

    @Test
    void loginRequiresActiveApprovedVerifiedAccountAndSelectedAccountType() throws Exception {
        saveActivePerson("persona@ejemplo.cl");
        saveOrganization("org@ejemplo.cl");
        saveAdmin("admin@ejemplo.cl");
        Account pending = Account.pendingPerson("pendiente@ejemplo.cl", passwordEncoder.encode(OLD_PASSWORD),
                OffsetDateTime.now(clock));
        accountRepository.saveAndFlush(pending);
        Account rejected = Account.pendingPerson("rechazada@ejemplo.cl", passwordEncoder.encode(OLD_PASSWORD),
                OffsetDateTime.now(clock));
        rejected.applyAdminDecision(ReviewDecision.REJECT, OffsetDateTime.now(clock));
        accountRepository.saveAndFlush(rejected);

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("pendiente@ejemplo.cl"))
                .isInstanceOf(UsernameNotFoundException.class);
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("rechazada@ejemplo.cl"))
                .isInstanceOf(UsernameNotFoundException.class);

        MvcResult personLogin = mockMvc.perform(post("/login").with(csrf())
                        .param("username", "persona@ejemplo.cl").param("password", OLD_PASSWORD)
                        .param("accountType", "PERSON"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/cuenta/acceso"))
                .andReturn();
        Cookie sessionCookie = personLogin.getResponse().getCookie("ENTRENOS_AUTH");
        assertThat(sessionCookie).isNotNull();
        assertThat(personLogin.getResponse().getHeader("Set-Cookie"))
                .contains("HttpOnly", "SameSite=Lax").doesNotContain("JSESSIONID", "Max-Age");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM account_session WHERE session_hash = ?",
                Integer.class, TokenHasher.sha256(sessionCookie.getValue()))).isEqualTo(1);
        mockMvc.perform(get("/cuenta/acceso").cookie(sessionCookie)).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Sesión iniciada")));
        mockMvc.perform(post("/logout").cookie(sessionCookie).with(csrf()))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?logout"));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM account_session WHERE session_hash = ?",
                Integer.class, TokenHasher.sha256(sessionCookie.getValue()))).isZero();
        mockMvc.perform(get("/cuenta/acceso").cookie(sessionCookie)).andExpect(status().is3xxRedirection());

        mockMvc.perform(post("/login").with(csrf())
                        .param("username", "persona@ejemplo.cl").param("password", OLD_PASSWORD)
                        .param("accountType", "ORGANIZATION"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?error"));
        mockMvc.perform(post("/login").with(csrf())
                        .param("username", "org@ejemplo.cl").param("password", OLD_PASSWORD)
                        .param("accountType", "ORGANIZATION"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/cuenta/acceso"));
        mockMvc.perform(post("/login").with(csrf())
                        .param("username", "admin@ejemplo.cl").param("password", OLD_PASSWORD)
                        .param("accountType", "PERSON"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/personas/revision"));
    }

    @Test
    void recoveryResponseDoesNotRevealWhetherEmailCanResetPassword() throws Exception {
        saveActivePerson("activa@ejemplo.cl");
        Account pending = Account.pendingPerson("pendiente-reset@ejemplo.cl", passwordEncoder.encode(OLD_PASSWORD),
                OffsetDateTime.now(clock));
        accountRepository.saveAndFlush(pending);

        MvcResult unknown = mockMvc.perform(post("/recuperar-contrasena").with(csrf())
                        .param("email", "desconocido@ejemplo.cl"))
                .andExpect(status().isOk()).andExpect(view().name("password-reset/requested"))
                .andReturn();
        MvcResult pendingResult = mockMvc.perform(post("/recuperar-contrasena").with(csrf())
                        .param("email", "pendiente-reset@ejemplo.cl"))
                .andExpect(status().isOk()).andExpect(view().name("password-reset/requested"))
                .andReturn();
        assertThat(pendingResult.getResponse().getContentAsString())
                .isEqualTo(unknown.getResponse().getContentAsString());

        doThrow(new MailSendException("SMTP no disponible")).when(mailSender).send(any(SimpleMailMessage.class));
        MvcResult activeFailure = mockMvc.perform(post("/recuperar-contrasena").with(csrf())
                        .param("email", "activa@ejemplo.cl"))
                .andExpect(status().isOk()).andExpect(view().name("password-reset/requested"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Esta página no confirma la entrega del correo")))
                .andReturn();
        assertThat(activeFailure.getResponse().getContentAsString())
                .isEqualTo(unknown.getResponse().getContentAsString());
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));
        assertThat(tokenRepository.findAll()).singleElement().satisfies(token -> {
            assertThat(token.getPurpose()).isEqualTo(TokenPurpose.PASSWORD_RESET);
            assertThat(token.getTokenHash()).hasSize(64);
            assertThat(token.getExpiresAt()).isEqualTo(token.getCreatedAt().plusMinutes(30));
        });
    }

    @Test
    void resetLinkIsInvalidatedByNewRequestAndIsSingleUse() {
        Account account = saveActivePerson("reset@ejemplo.cl");
        passwordResetService.requestReset(account.getEmailNormalized(), "192.0.2.1");
        String firstToken = rawTokenFrom(captureMail().getText());
        AccountToken firstStored = tokenRepository.findByTokenHashAndPurpose(
                TokenHasher.sha256(firstToken), TokenPurpose.PASSWORD_RESET).orElseThrow();
        String previousSessionHash = TokenHasher.sha256("sesion-existente-de-prueba");
        OffsetDateTime now = OffsetDateTime.now(clock);
        jdbcTemplate.update("INSERT INTO account_session (session_hash, account_id, created_at, last_access_at, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?)", previousSessionHash, account.getId(), now, now, now.plusMinutes(30));

        passwordResetService.requestReset(account.getEmailNormalized(), "192.0.2.1");
        String secondToken = rawTokenFrom(captureMail().getText());
        AccountToken secondStored = tokenRepository.findByTokenHashAndPurpose(
                TokenHasher.sha256(secondToken), TokenPurpose.PASSWORD_RESET).orElseThrow();

        assertThat(tokenRepository.findById(firstStored.getId()).orElseThrow().getUsedAt()).isNotNull();
        assertThat(passwordResetService.isUsable(firstToken)).isFalse();
        assertThatThrownBy(() -> passwordResetService.resetPassword(firstToken, "otra-clave-segura"))
                .isInstanceOf(InvalidPasswordResetTokenException.class);
        assertThat(passwordResetService.isUsable(secondToken)).isTrue();
        passwordResetService.resetPassword(secondToken, "clave-nueva-segura");

        Account updated = accountRepository.findByEmailNormalized(account.getEmailNormalized()).orElseThrow();
        assertThat(passwordEncoder.matches("clave-nueva-segura", updated.getPasswordHash())).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM account_session WHERE session_hash = ?",
                Integer.class, previousSessionHash)).isZero();
        assertThat(passwordResetService.isUsable(secondToken)).isFalse();
        assertThatThrownBy(() -> passwordResetService.resetPassword(secondToken, "otra-clave-segura"))
                .isInstanceOf(InvalidPasswordResetTokenException.class);
    }

    @Test
    void resetEmailIsSentAfterTokenCommitAndSmtpFailureDoesNotUndoToken() throws Exception {
        Account account = saveActivePerson("commit-reset@ejemplo.cl");
        doAnswer(invocation -> {
            try (var connection = dataSource.getConnection();
                 var statement = connection.prepareStatement(
                         "select count(*) from account_token where account_id = ? and purpose = 'PASSWORD_RESET'")) {
                statement.setObject(1, account.getId());
                try (var result = statement.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getLong(1)).isEqualTo(1);
                }
            } catch (SQLException exception) {
                throw new AssertionError("No se pudo verificar el commit antes del correo de recuperación.", exception);
            }
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        passwordResetService.requestReset(account.getEmailNormalized(), "192.0.2.2");
        assertThat(passwordResetService.isUsable(rawTokenFrom(captureMail().getText()))).isTrue();

        doThrow(new MailSendException("SMTP no disponible")).when(mailSender).send(any(SimpleMailMessage.class));
        passwordResetService.requestReset(account.getEmailNormalized(), "192.0.2.3");
        assertThat(tokenRepository.findAll()).hasSize(2);
    }

    @Test
    void passwordResetCannotBeUsedConcurrentlyTwice() throws Exception {
        Account account = saveActivePerson("concurrente-reset@ejemplo.cl");
        passwordResetService.requestReset(account.getEmailNormalized(), "192.0.2.4");
        String token = rawTokenFrom(captureMail().getText());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> first = executor.submit(() -> useToken(start, token, "primera-clave-segura"));
            Future<Boolean> second = executor.submit(() -> useToken(start, token, "segunda-clave-segura"));
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS) ^ second.get(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void persistentRateLimitCountsBothAccountAndClientAddressAttempts() {
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(rateLimitService.allowLoginAttempt("limit@ejemplo.cl", "192.0.2.5")).isTrue();
        }
        assertThat(rateLimitService.allowLoginAttempt("limit@ejemplo.cl", "192.0.2.5")).isFalse();
        assertThat(rateLimitService.allowLoginAttempt("otra@ejemplo.cl", "192.0.2.5")).isFalse();

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(rateLimitService.allowPasswordResetRequest("reset-limit@ejemplo.cl", "192.0.2.6"))
                    .isTrue();
        }
        assertThat(rateLimitService.allowPasswordResetRequest("reset-limit@ejemplo.cl", "192.0.2.6")).isFalse();
    }

    @Test
    void expiredResetTokenCannotChangePassword() {
        Account account = saveActivePerson("vencido-reset@ejemplo.cl");
        String rawToken = "token-recuperacion-vencido";
        OffsetDateTime expiredAt = OffsetDateTime.now(clock).minusMinutes(1);
        tokenRepository.saveAndFlush(new AccountToken(account, TokenPurpose.PASSWORD_RESET,
                TokenHasher.sha256(rawToken), expiredAt.minusMinutes(30), expiredAt));

        assertThat(passwordResetService.isUsable(rawToken)).isFalse();
        assertThatThrownBy(() -> passwordResetService.resetPassword(rawToken, "clave-nueva-segura"))
                .isInstanceOf(InvalidPasswordResetTokenException.class);
        assertThat(passwordEncoder.matches(OLD_PASSWORD,
                accountRepository.findById(account.getId()).orElseThrow().getPasswordHash())).isTrue();
    }

    @Test
    void resetRejectsPasswordsThatExceedBcryptUtf8Limit() {
        assertThatThrownBy(() -> passwordResetService.resetPassword("token-no-utilizable", "🙂".repeat(19)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("longitud");
    }

    private Account saveActivePerson(String email) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        Account person = Account.pendingPerson(email, passwordEncoder.encode(OLD_PASSWORD), now);
        person.markEmailVerified(now);
        person.applyAdminDecision(ReviewDecision.APPROVE, now);
        return accountRepository.saveAndFlush(person);
    }

    private void saveOrganization(String email) {
        jdbcTemplate.update("INSERT INTO account (id, account_type, email_normalized, password_hash, status, "
                        + "email_verified, admin_approved, created_at, version) VALUES (?, 'ORGANIZATION', ?, ?, 'ACTIVE', TRUE, TRUE, ?, 0)",
                java.util.UUID.randomUUID(), email, passwordEncoder.encode(OLD_PASSWORD), OffsetDateTime.now(clock));
    }

    private void saveAdmin(String email) {
        accountRepository.saveAndFlush(Account.initialAdmin(email, passwordEncoder.encode(OLD_PASSWORD),
                OffsetDateTime.now(clock)));
    }

    private boolean useToken(CountDownLatch start, String token, String password) throws Exception {
        start.await();
        try {
            passwordResetService.resetPassword(token, password);
            return true;
        } catch (InvalidPasswordResetTokenException exception) {
            return false;
        }
    }

    private SimpleMailMessage captureMail() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, org.mockito.Mockito.atLeastOnce()).send(captor.capture());
        return captor.getAllValues().getLast();
    }

    private static String rawTokenFrom(String body) {
        Matcher matcher = TOKEN_PATTERN.matcher(body);
        if (!matcher.find()) {
            throw new AssertionError("No se encontró el enlace de recuperación en el correo.");
        }
        return matcher.group(1);
    }
}
