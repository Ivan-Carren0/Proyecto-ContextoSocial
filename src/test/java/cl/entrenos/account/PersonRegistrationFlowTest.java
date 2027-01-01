package cl.entrenos.account;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.AccountToken;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TokenPurpose;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AccountTokenRepository;
import cl.entrenos.account.persistence.AdminAccountReviewRepository;
import cl.entrenos.account.security.AccountUserDetailsService;
import cl.entrenos.account.service.AdminReviewService;
import cl.entrenos.account.service.AdminBootstrapService;
import cl.entrenos.account.service.EmailAlreadyRegisteredException;
import cl.entrenos.account.service.EmailVerificationService;
import cl.entrenos.account.service.InvalidRegistrationDataException;
import cl.entrenos.account.service.InvalidVerificationTokenException;
import cl.entrenos.account.service.PersonRegistrationService;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import cl.entrenos.account.service.TokenHasher;
import cl.entrenos.account.web.RegistrationForm;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailSendException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.context.support.WithMockUser;

import java.sql.SQLException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PersonRegistrationFlowTest {

    @TestConfiguration
    static class RegistrationClockConfiguration {

        @Bean
        @Primary
        Clock registrationTestClock() {
            return Clock.fixed(Instant.parse("2027-01-01T17:00:00.000000500Z"), ZoneOffset.UTC);
        }
    }

    private static final Pattern TOKEN_PATTERN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    private PersonRegistrationService registrationService;

    @Autowired
    private RegistrationOptionsProperties registrationOptions;

    @Autowired
    private EmailVerificationService verificationService;

    @Autowired
    private Clock clock;

    @Autowired
    private AdminReviewService adminReviewService;

    @Autowired
    private AdminBootstrapService adminBootstrapService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private AccountTokenRepository tokenRepository;

    @Autowired
    private AdminAccountReviewRepository reviewRepository;

    @Autowired
    private AccountUserDetailsService userDetailsService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void clearRegistrationData() {
        jdbcTemplate.update("delete from admin_account_review");
        jdbcTemplate.update("delete from account_token");
        jdbcTemplate.update("delete from person_profile_interest");
        jdbcTemplate.update("delete from person_profile");
        jdbcTemplate.update("delete from account");
    }

    @Test
    void registrationPersistsPendingAccountAndSendsHashedOneUseVerificationToken() {
        registrationService.register(form("  Ada@Ejemplo.cl  "));

        Account account = accountRepository.findByEmailNormalized("ada@ejemplo.cl").orElseThrow();
        assertThat(account.getAccountType()).isEqualTo(AccountType.PERSON);
        assertThat(account.getStatus()).isEqualTo(AccountStatus.PENDING_REVIEW);
        assertThat(account.isEmailVerified()).isFalse();
        assertThat(account.isAdminApproved()).isFalse();
        assertThat(account.getPasswordHash()).isNotEqualTo("segura-para-pruebas")
                .startsWith("$2a$");
        assertThat(passwordEncoder.matches("segura-para-pruebas", account.getPasswordHash())).isTrue();
        assertThat(account.getPersonProfile().getDisplayName()).isEqualTo("Ada Prueba");
        assertThat(account.getPersonProfile().getBirthYear()).isEqualTo(1958);
        assertThat(account.getPersonProfile().getPersonalGoal()).isNull();
        assertThat(account.getPersonProfile().getCommune()).isNull();
        assertThat(account.getPersonProfile().getInterests()).containsExactlyInAnyOrder("Caminatas", "Lectura");
        assertThat(account.getPersonProfile().isLocationEnabled()).isFalse();
        assertThat(account.getPersonProfile().getApproximateLatitude()).isNull();
        assertThat(account.getPersonProfile().getApproximateLongitude()).isNull();

        SimpleMailMessage message = captureVerificationMessage();
        String rawToken = rawTokenFrom(message.getText());
        String tokenHash = TokenHasher.sha256(rawToken);
        AccountToken storedToken = tokenRepository
                .findByTokenHashAndPurpose(tokenHash, TokenPurpose.EMAIL_VERIFICATION).orElseThrow();
        assertThat(storedToken.getTokenHash()).isNotEqualTo(rawToken);
        assertThat(storedToken.getExpiresAt()).isEqualTo(storedToken.getCreatedAt().plusHours(24));
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("ada@ejemplo.cl"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void registrationCanStoreOnlyAnExplicitlyRequestedApproximateLocation() {
        RegistrationForm form = form("ubicacion@ejemplo.cl");
        form.setCommune("Temuco");
        form.setLocationEnabled(true);
        form.setApproximateLatitude(new BigDecimal("-38.73504"));
        form.setApproximateLongitude(new BigDecimal("-72.58606"));

        registrationService.register(form);

        PersonProfile profile = accountRepository.findByEmailNormalized("ubicacion@ejemplo.cl")
                .orElseThrow().getPersonProfile();
        assertThat(profile.isLocationEnabled()).isTrue();
        assertThat(profile.getApproximateLatitude()).isEqualByComparingTo("-38.7350");
        assertThat(profile.getApproximateLongitude()).isEqualByComparingTo("-72.5861");
        assertThat(profile.getCommune()).isEqualTo("Temuco");
    }

    @Test
    void registrationRejectsIncompleteOrOutOfRangeRequestedLocationWithoutCreatingAccount() {
        RegistrationForm incomplete = form("ubicacion-incompleta@ejemplo.cl");
        incomplete.setLocationEnabled(true);
        incomplete.setApproximateLatitude(new BigDecimal("-38.735"));

        assertThatThrownBy(() -> registrationService.register(incomplete))
                .isInstanceOf(InvalidRegistrationDataException.class)
                .hasMessageContaining("ubicación no es válida");

        RegistrationForm outOfRange = form("ubicacion-fuera-rango@ejemplo.cl");
        outOfRange.setLocationEnabled(true);
        outOfRange.setApproximateLatitude(new BigDecimal("-91"));
        outOfRange.setApproximateLongitude(new BigDecimal("-72.5"));

        assertThatThrownBy(() -> registrationService.register(outOfRange))
                .isInstanceOf(InvalidRegistrationDataException.class)
                .hasMessageContaining("ubicación no es válida");
        assertThat(accountRepository.findByEmailNormalized("ubicacion-incompleta@ejemplo.cl")).isEmpty();
        assertThat(accountRepository.findByEmailNormalized("ubicacion-fuera-rango@ejemplo.cl")).isEmpty();
    }

    @Test
    void verificationEmailIsSentOnlyAfterAccountCommit() {
        String email = "despues-del-commit@ejemplo.cl";
        doAnswer(invocation -> {
            try (var connection = dataSource.getConnection();
                 var statement = connection.prepareStatement(
                         "select count(*) from account where email_normalized = ?")) {
                statement.setString(1, email);
                try (var result = statement.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getLong(1)).isEqualTo(1);
                }
            } catch (SQLException exception) {
                throw new AssertionError("No se pudo verificar el commit antes del envío SMTP.", exception);
            }
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));

        registrationService.register(form(email));

        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void registrationUsesConfiguredCommunesAndLeavesCommuneOptional() {
        assertThat(registrationOptions.getCommuneOptions()).containsExactly(
                "Angol", "Carahue", "Cholchol", "Collipulli", "Cunco", "Curacautín",
                "Curarrehue", "Ercilla", "Freire", "Galvarino", "Gorbea", "Lautaro",
                "Loncoche", "Lonquimay", "Los Sauces", "Lumaco", "Melipeuco", "Nueva Imperial",
                "Padre Las Casas", "Perquenco", "Pitrufquén", "Pucón", "Purén", "Renaico",
                "Saavedra", "Temuco", "Teodoro Schmidt", "Toltén", "Traiguén", "Victoria",
                "Vilcún", "Villarrica");
        assertThat(registrationOptions.getPersonalGoalOptions()).contains("Conocer personas nuevas");

        RegistrationForm withoutCommune = form("sin-comuna@ejemplo.cl");
        registrationService.register(withoutCommune);
        assertThat(accountRepository.findByEmailNormalized("sin-comuna@ejemplo.cl").orElseThrow()
                .getPersonProfile().getCommune()).isNull();

        RegistrationForm outsideConfiguredCommunes = form("fuera-lista@ejemplo.cl");
        outsideConfiguredCommunes.setCommune("Santiago");
        assertThatThrownBy(() -> registrationService.register(outsideConfiguredCommunes))
                .isInstanceOf(InvalidRegistrationDataException.class)
                .hasMessageContaining("comuna disponible");
        assertThat(accountRepository.findByEmailNormalized("fuera-lista@ejemplo.cl")).isEmpty();

        RegistrationForm configuredCommune = form("temuco@ejemplo.cl");
        configuredCommune.setCommune("Temuco");
        configuredCommune.setPersonalGoal("Conocer personas nuevas");
        registrationService.register(configuredCommune);
        Account saved = accountRepository.findByEmailNormalized("temuco@ejemplo.cl").orElseThrow();
        assertThat(saved.getPersonProfile().getCommune()).isEqualTo("Temuco");
        assertThat(saved.getPersonProfile().getPersonalGoal()).isEqualTo("Conocer personas nuevas");
    }

    @Test
    void accountActivatesOnlyAfterBothEmailVerificationAndAdminApproval() {
        Account admin = saveAdmin();
        registrationService.register(form("persona@ejemplo.cl"));
        Account person = accountRepository.findByEmailNormalized("persona@ejemplo.cl").orElseThrow();
        String rawToken = rawTokenFrom(captureVerificationMessage().getText());

        adminReviewService.reviewPerson(person.getId(), admin.getEmailNormalized(),
                ReviewDecision.APPROVE, "Datos revisados");
        Account approvedButUnverified = accountRepository.findById(person.getId()).orElseThrow();
        assertThat(approvedButUnverified.getStatus()).isEqualTo(AccountStatus.PENDING_REVIEW);
        assertThat(approvedButUnverified.isAdminApproved()).isTrue();

        verificationService.verify(rawToken);
        Account active = accountRepository.findById(person.getId()).orElseThrow();
        assertThat(active.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(active.isEmailVerified()).isTrue();
        assertThat(reviewRepository.findAll()).singleElement().satisfies(review -> {
            assertThat(review.getAdmin().getId()).isEqualTo(admin.getId());
            assertThat(review.getDecision()).isEqualTo(ReviewDecision.APPROVE);
            assertThat(review.getReason()).isEqualTo("Datos revisados");
            assertThat(review.getReviewedAt()).isNotNull();
        });
        assertThat(userDetailsService.loadUserByUsername("persona@ejemplo.cl").getAuthorities())
                .extracting(org.springframework.security.core.GrantedAuthority::getAuthority)
                .containsExactly("ROLE_PERSON");
    }

    @Test
    void verificationBeforeApprovalLeavesAccountPendingUntilAdminDecision() {
        Account admin = saveAdmin();
        registrationService.register(form("otra@ejemplo.cl"));
        Account person = accountRepository.findByEmailNormalized("otra@ejemplo.cl").orElseThrow();
        String rawToken = rawTokenFrom(captureVerificationMessage().getText());

        verificationService.verify(rawToken);
        Account verifiedButPending = accountRepository.findById(person.getId()).orElseThrow();
        assertThat(verifiedButPending.isEmailVerified()).isTrue();
        assertThat(verifiedButPending.getStatus()).isEqualTo(AccountStatus.PENDING_REVIEW);

        adminReviewService.reviewPerson(person.getId(), admin.getEmailNormalized(),
                ReviewDecision.APPROVE, "Revisión correcta");
        assertThat(accountRepository.findById(person.getId()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void normalizedDuplicateEmailIsRejected() {
        registrationService.register(form("Persona@Ejemplo.cl"));

        assertThatThrownBy(() -> registrationService.register(form(" persona@ejemplo.cl ")))
                .isInstanceOf(EmailAlreadyRegisteredException.class);
        assertThat(accountRepository.count()).isEqualTo(1);
    }

    @Test
    void serviceRejectsInvalidEmailAndOverlongPasswordBeforePersisting() {
        RegistrationForm invalidEmail = form("no-es-un-correo");
        assertThatThrownBy(() -> registrationService.register(invalidEmail))
                .isInstanceOf(ConstraintViolationException.class);

        RegistrationForm overlongPassword = form("larga@ejemplo.cl");
        overlongPassword.setPassword("a".repeat(65));
        assertThatThrownBy(() -> registrationService.register(overlongPassword))
                .isInstanceOf(ConstraintViolationException.class);
        assertThat(accountRepository.count()).isZero();
    }

    @Test
    void mailFailureAfterCommitLeavesTheAccountPendingAndDoesNotClaimDelivery() throws Exception {
        doThrow(new MailSendException("SMTP no disponible"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        mockMvc.perform(post("/registro")
                        .with(csrf())
                        .param("displayName", "Ada Prueba")
                        .param("email", "correo-fallido@ejemplo.cl")
                        .param("password", "segura-para-pruebas")
                        .param("birthYear", "1958"))
                .andExpect(status().isOk())
                .andExpect(view().name("registration/pending"))
                .andExpect(model().attribute("emailDeliveryUnconfirmed", true))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "No pudimos confirmar el envío del correo")));

        Account pending = accountRepository.findByEmailNormalized("correo-fallido@ejemplo.cl").orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(AccountStatus.PENDING_REVIEW);
        assertThat(pending.isEmailVerified()).isFalse();
        assertThat(tokenRepository.findTopByAccount_IdAndPurposeOrderByCreatedAtDesc(
                pending.getId(), TokenPurpose.EMAIL_VERIFICATION)).isPresent();
        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    @WithMockUser(roles = "PERSON")
    void personalAccountCannotAccessAdministrativeReviewQueue() throws Exception {
        mockMvc.perform(get("/admin/personas/revision").accept(MediaType.TEXT_HTML))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectionIsAuditedAndPreventsLaterVerification() {
        Account admin = saveAdmin();
        registrationService.register(form("rechazada@ejemplo.cl"));
        Account person = accountRepository.findByEmailNormalized("rechazada@ejemplo.cl").orElseThrow();
        String rawToken = rawTokenFrom(captureVerificationMessage().getText());

        adminReviewService.reviewPerson(person.getId(), admin.getEmailNormalized(),
                ReviewDecision.REJECT, "No fue posible validar los datos");

        assertThat(accountRepository.findById(person.getId()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.REJECTED);
        assertThat(reviewRepository.findAll()).singleElement()
                .satisfies(review -> assertThat(review.getDecision()).isEqualTo(ReviewDecision.REJECT));
        assertThatThrownBy(() -> verificationService.verify(rawToken))
                .isInstanceOf(InvalidVerificationTokenException.class);
    }

    @Test
    void verificationTokenCannotBeUsedTwice() {
        registrationService.register(form("uso-unico@ejemplo.cl"));
        String rawToken = rawTokenFrom(captureVerificationMessage().getText());

        verificationService.verify(rawToken);

        assertThatThrownBy(() -> verificationService.verify(rawToken))
                .isInstanceOf(InvalidVerificationTokenException.class);
    }

    @Test
    void expiredVerificationTokenIsRejected() {
        Account person = Account.pendingPerson("vencida@ejemplo.cl",
                passwordEncoder.encode("segura-para-pruebas"), OffsetDateTime.now(clock).minusDays(2));
        person.attachPersonProfile(new PersonProfile("Persona Prueba", 1958, null, null, Set.of()));
        accountRepository.saveAndFlush(person);
        String rawToken = "token-de-prueba-expirado";
        tokenRepository.saveAndFlush(new AccountToken(person, TokenPurpose.EMAIL_VERIFICATION,
                TokenHasher.sha256(rawToken), OffsetDateTime.now(clock).minusDays(2),
                OffsetDateTime.now(clock).minusDays(1)));

        assertThatThrownBy(() -> verificationService.verify(rawToken))
                .isInstanceOf(InvalidVerificationTokenException.class);
        assertThat(accountRepository.findById(person.getId()).orElseThrow().isEmailVerified()).isFalse();
    }

    @Test
    void resendIsRateLimitedAndDoesNotRevealUnknownEmails() {
        registrationService.register(form("reenvio@ejemplo.cl"));

        verificationService.requestResend("reenvio@ejemplo.cl");
        verificationService.requestResend("desconocido@ejemplo.cl");

        verify(mailSender, times(1)).send(org.mockito.ArgumentMatchers.any(SimpleMailMessage.class));
    }

    @Test
    void resendKeepsGenericResponseWhenEmailDeliveryFails() throws Exception {
        Account person = Account.pendingPerson("smtp-reenvio@ejemplo.cl",
                passwordEncoder.encode("segura-para-pruebas"), OffsetDateTime.now(clock).minusHours(1));
        person.attachPersonProfile(new PersonProfile("Persona Prueba", 1958, null, null, Set.of()));
        accountRepository.saveAndFlush(person);
        tokenRepository.saveAndFlush(new AccountToken(person, TokenPurpose.EMAIL_VERIFICATION, "hash-smtp-anterior",
                OffsetDateTime.now(clock).minusMinutes(5), OffsetDateTime.now(clock).plusHours(19)));
        doThrow(new MailSendException("SMTP no disponible"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        mockMvc.perform(post("/registro/reenvio")
                        .with(csrf())
                        .param("email", person.getEmailNormalized()))
                .andExpect(status().isOk())
                .andExpect(view().name("registration/pending"))
                .andExpect(model().attribute("resendRequested", true))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Esta página no confirma la entrega del correo")));

        assertThat(tokenRepository.findTopByAccount_IdAndPurposeOrderByCreatedAtDesc(
                person.getId(), TokenPurpose.EMAIL_VERIFICATION)).hasValueSatisfying(token ->
                assertThat(token.getTokenHash()).isNotEqualTo("hash-smtp-anterior"));
    }

    @Test
    void resendAfterCooldownExpiresPreviousTokenAndIssuesOnlyOneActiveToken() {
        Account person = Account.pendingPerson("reenvio-tardio@ejemplo.cl",
                passwordEncoder.encode("segura-para-pruebas"), OffsetDateTime.now(clock).minusHours(2));
        person.attachPersonProfile(new PersonProfile("Persona Prueba", 1890, null, null, Set.of()));
        accountRepository.saveAndFlush(person);
        String previousRawToken = "token-anterior-de-verificacion";
        AccountToken previous = new AccountToken(person, TokenPurpose.EMAIL_VERIFICATION,
                TokenHasher.sha256(previousRawToken), OffsetDateTime.now(clock).minusMinutes(5),
                OffsetDateTime.now(clock).plusHours(19));
        tokenRepository.saveAndFlush(previous);

        verificationService.requestResend(person.getEmailNormalized());

        AccountToken expiredPrevious = tokenRepository.findById(previous.getId()).orElseThrow();
        assertThat(verificationService.isUsable(previousRawToken)).isFalse();
        assertThat(expiredPrevious.getUsedAt()).isNotNull();
        assertThatThrownBy(() -> verificationService.verify(previousRawToken))
                .isInstanceOf(InvalidVerificationTokenException.class);
        SimpleMailMessage newMessage = captureVerificationMessage();
        String newRawToken = rawTokenFrom(newMessage.getText());
        assertThat(tokenRepository.findByTokenHashAndPurpose(TokenHasher.sha256(newRawToken),
                TokenPurpose.EMAIL_VERIFICATION)).isPresent();
        assertThat(verificationService.isUsable(newRawToken)).isTrue();
        assertThat(tokenRepository.findAll().stream()
                .filter(token -> token.getAccount().getId().equals(person.getId()))
                .filter(token -> token.getPurpose() == TokenPurpose.EMAIL_VERIFICATION)
                .filter(token -> token.getUsedAt() == null))
                .hasSize(1);
        assertThat(accountRepository.findByEmailNormalized(person.getEmailNormalized()).orElseThrow()
                .getPersonProfile().getBirthYear()).isEqualTo(1890);
    }

    @Test
    void adminBootstrapDoesNotOverwriteAnExistingAccount() {
        adminBootstrapService.bootstrap("admin@ejemplo.cl", "admin-seguro-para-pruebas", false);
        Account first = accountRepository.findByEmailNormalized("admin@ejemplo.cl").orElseThrow();

        adminBootstrapService.bootstrap("admin@ejemplo.cl", "contraseña-diferente", false);

        Account afterRestart = accountRepository.findByEmailNormalized("admin@ejemplo.cl").orElseThrow();
        assertThat(accountRepository.countByAccountType(AccountType.ADMIN)).isEqualTo(1);
        assertThat(afterRestart.getPasswordHash()).isEqualTo(first.getPasswordHash());
        assertThat(passwordEncoder.matches("admin-seguro-para-pruebas", afterRestart.getPasswordHash())).isTrue();
    }

    @Test
    void productionBootstrapRequiresBothVariablesWhenNoAdminExists() {
        assertThatThrownBy(() -> adminBootstrapService.bootstrap("", "", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ENTRENOS_ADMIN_EMAIL");
        assertThat(accountRepository.countByAccountType(AccountType.ADMIN)).isZero();
    }

    private Account saveAdmin() {
        Account admin = Account.initialAdmin("admin@ejemplo.cl",
                passwordEncoder.encode("admin-seguro-para-pruebas"), OffsetDateTime.now(clock));
        return accountRepository.saveAndFlush(admin);
    }

    private SimpleMailMessage captureVerificationMessage() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        return captor.getValue();
    }

    private static String rawTokenFrom(String body) {
        Matcher matcher = TOKEN_PATTERN.matcher(body);
        if (!matcher.find()) {
            throw new AssertionError("No se encontró el token en el correo capturado.");
        }
        return matcher.group(1);
    }

    private static RegistrationForm form(String email) {
        RegistrationForm form = new RegistrationForm();
        form.setDisplayName("Ada Prueba");
        form.setEmail(email);
        form.setPassword("segura-para-pruebas");
        form.setBirthYear(1958);
        form.setInterests(Set.of("Caminatas", "Lectura"));
        return form;
    }
}
