package cl.entrenos.moderation;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountToken;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.domain.TokenPurpose;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AccountTokenRepository;
import cl.entrenos.account.service.InvalidPasswordResetTokenException;
import cl.entrenos.account.service.PasswordResetService;
import cl.entrenos.account.service.PersonProfileService;
import cl.entrenos.account.persistence.OrganizationVerificationRevocationRepository;
import cl.entrenos.account.service.TokenHasher;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCancellationNotice;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityCancellationNoticeRepository;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.SavedActivityService;
import cl.entrenos.moderation.domain.ModerationDecision;
import cl.entrenos.moderation.domain.ModerationReason;
import cl.entrenos.moderation.domain.ModerationReportStatus;
import cl.entrenos.moderation.domain.ModerationTargetType;
import cl.entrenos.moderation.persistence.ModerationReportRepository;
import cl.entrenos.moderation.persistence.PersonSanctionRepository;
import cl.entrenos.moderation.service.ModerationService;
import cl.entrenos.moderation.service.AccountBlockService;
import cl.entrenos.trust.persistence.AccountBlockRepository;
import cl.entrenos.trust.domain.Friendship;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.persistence.FriendshipRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ModerationIntegrationTest.ClockConfiguration.class)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:rf23-moderation-integration;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class ModerationIntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-31T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AccountRepository accountRepository;
    @Autowired private AccountTokenRepository accountTokenRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private ActivityEnrollmentRepository enrollmentRepository;
    @Autowired private OrganizationProfileRepository organizationProfileRepository;
    @Autowired private AccountBlockRepository accountBlockRepository;
    @Autowired private FriendshipRepository friendshipRepository;
    @Autowired private ModerationReportRepository reportRepository;
    @Autowired private PersonSanctionRepository sanctionRepository;
    @Autowired private ActivityCancellationNoticeRepository noticeRepository;
    @Autowired private OrganizationVerificationRevocationRepository revocationRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private MutableClock clock;
    @Autowired private ModerationService moderationService;
    @Autowired private AccountBlockService blockService;
    @Autowired private PersonProfileService personProfileService;
    @Autowired private SavedActivityService savedActivityService;
    @Autowired private PasswordResetService passwordResetService;
    @MockitoBean private JavaMailSender mailSender;

    private String passwordHash;
    private Account reporter;
    private Account target;
    private Account other;
    private Account administrator;
    private long reportsBefore;
    private long blocksBefore;

    @BeforeEach
    void setUp() {
        clock.setInstant(BASE);
        passwordHash = passwordEncoder.encode("ClavePrueba2026!");
        reporter = savePerson("Reportante");
        target = savePerson("Persona objetivo");
        other = savePerson("Tercera persona");
        administrator = accountRepository.saveAndFlush(
                Account.initialAdmin(uniqueEmail(), passwordHash, now()));
        reportsBefore = reportRepository.count();
        blocksBefore = accountBlockRepository.count();
    }

    @Test
    void blockAndUnblockAreOwnCsrfProtectedAndEnforcePairPrivacy() throws Exception {
        Friendship friendship = Friendship.request(reporter, target, now());
        friendship.accept(target, now());
        friendshipRepository.saveAndFlush(friendship);
        mockMvc.perform(post("/api/me/blocks/" + target.getId())
                        .with(user(reporter.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/me/blocks/" + target.getId())
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accountId").value(target.getId().toString()))
                .andExpect(jsonPath("$.displayName").value("Persona objetivo"));
        mockMvc.perform(post("/api/me/blocks/" + target.getId())
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isOk());
        assertThat(accountBlockRepository.count()).isEqualTo(blocksBefore + 1);

        assertThat(accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(
                reporter.getId(), target.getId())).isTrue();

        mockMvc.perform(get("/personas/" + reporter.getId() + "/perfil")
                        .with(user(target.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/personas/" + reporter.getId() + "/perfil")
                        .with(user(other.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/personas/" + reporter.getId() + "/perfil"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/me/blocks")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].accountId").value(target.getId().toString()));

        Activity sharedActivity = saveActivity(other);
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(reporter, sharedActivity, now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(target, sharedActivity, now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(other, sharedActivity, now()));
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(
                reporter.getId(), sharedActivity.getId()).orElseThrow().getStatus())
                .isEqualTo(ActivityEnrollmentStatus.CONFIRMED);
        assertThat(friendshipRepository.findById(friendship.getId()).orElseThrow().getState())
                .isEqualTo(FriendshipState.ACTIVE);
        mockMvc.perform(get("/api/actividades/" + sharedActivity.getId() + "/participantes")
                        .with(user(target.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].displayName").isNotEmpty())
                .andExpect(jsonPath("$[*].displayName").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem("Reportante"))));
        mockMvc.perform(get("/api/actividades/" + sharedActivity.getId() + "/participantes")
                        .with(user(other.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].displayName").value(org.hamcrest.Matchers.hasItem("Reportante")));

        mockMvc.perform(delete("/api/me/blocks/" + target.getId())
                        .with(user(reporter.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/me/blocks/" + target.getId())
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/personas/" + reporter.getId() + "/perfil")
                        .with(user(target.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/me/blocks/" + target.getId())
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isOk());
        assertThat(accountBlockRepository.count()).isEqualTo(blocksBefore + 1);
        assertThat(accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(
                reporter.getId(), target.getId())).isTrue();
    }

    @Test
    void blockCannotBeUsedByOrganizationAdminOrForSelf() throws Exception {
        Account organization = saveOrganization();
        mockMvc.perform(post("/api/me/blocks/" + target.getId())
                        .with(user(organization.getEmailNormalized()).roles("ORGANIZATION"))
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/me/blocks/" + target.getId())
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/me/blocks/" + reporter.getId())
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isBadRequest());
        assertThat(accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(
                reporter.getId(), target.getId())).isFalse();
    }

    @Test
    void oppositeConcurrentBlocksUseStableAccountLockOrder() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> blockWhenReleased(
                    reporter.getEmailNormalized(), target.getId(), ready, start));
            Future<Boolean> second = executor.submit(() -> blockWhenReleased(
                    target.getEmailNormalized(), reporter.getId(), ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }
        assertThat(accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(
                reporter.getId(), target.getId())).isTrue();
        assertThat(accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(
                target.getId(), reporter.getId())).isTrue();
    }

    @Test
    void reportsRequireEligiblePersonAndOthersDescription() throws Exception {
        byte[] missingOtherDescription = reportBody("PERSON", target.getId(), null, "OTROS", null);
        mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(missingOtherDescription))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody("PERSON", target.getId(), null, "OTROS", "Razón de prueba")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/reports")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody("PERSON", target.getId(), null, "ACOSO_O_INTIMIDACION", null)))
                .andExpect(status().isForbidden());
        assertThat(reportRepository.count()).isEqualTo(reportsBefore);
    }

    @Test
    void reportDescriptionsEnforceConditionalUnicodeCodePointLimitWithoutEchoingText() throws Exception {
        String maxDescription = "🙂".repeat(2_000);
        mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody("PERSON", target.getId(), null, "OTROS", maxDescription)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));

        String tooLong = "🙂".repeat(2_001);
        MvcResult tooLongResponse = mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody("PERSON", target.getId(), null, "OTROS", tooLong)))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertThat(tooLongResponse.getResponse().getContentAsString()).doesNotContain(tooLong);

        mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody("PERSON", target.getId(), null, "OTROS", "   ")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody("PERSON", target.getId(), null,
                                "ACOSO_O_INTIMIDACION", "texto que no aplica")))
                .andExpect(status().isBadRequest());

        assertThatThrownBy(() -> moderationService.createReport(reporter.getEmailNormalized(),
                new ModerationService.CreateReportCommand(ModerationTargetType.PERSON, target.getId(), null,
                        ModerationReason.OTROS, tooLong)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(() -> moderationService.createReport(reporter.getEmailNormalized(),
                new ModerationService.CreateReportCommand(ModerationTargetType.PERSON, target.getId(), null,
                        ModerationReason.ACOSO_O_INTIMIDACION, "texto que no aplica")))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    void administrativeDecisionReasonUsesFiveHundredUnicodeCodePointLimit() throws Exception {
        UUID reportId = createPersonReport();
        String tooLong = "🙂".repeat(501);
        assertThatThrownBy(() -> moderationService.decide(administrator.getEmailNormalized(), reportId,
                ModerationDecision.NO_VIOLATION, "   "))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(() -> moderationService.decide(administrator.getEmailNormalized(), reportId,
                ModerationDecision.NO_VIOLATION, tooLong))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        MvcResult invalidResponse = mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(java.util.Map.of(
                                "decision", "NO_VIOLATION", "reason", tooLong))))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertThat(invalidResponse.getResponse().getContentAsString()).doesNotContain(tooLong);
        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"NO_VIOLATION\",\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest());
        assertThat(reportRepository.findById(reportId).orElseThrow().getStatus())
                .isEqualTo(ModerationReportStatus.PENDING);

        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(java.util.Map.of(
                                "decision", "NO_VIOLATION", "reason", "🙂".repeat(500)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_VIOLATION"));
    }

    @Test
    void sanctionLiftReasonUsesFiveHundredUnicodeCodePointLimit() throws Exception {
        UUID reportId = createPersonReport();
        moderationService.decide(administrator.getEmailNormalized(), reportId,
                ModerationDecision.CONFIRMED_VIOLATION, "Infracción confirmada");
        String tooLong = "🙂".repeat(501);
        assertThatThrownBy(() -> moderationService.liftPersonSanction(
                administrator.getEmailNormalized(), target.getId(), "   "))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(() -> moderationService.liftPersonSanction(
                administrator.getEmailNormalized(), target.getId(), tooLong))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        MvcResult invalidResponse = mockMvc.perform(post("/admin/cuentas/" + target.getId() + "/sancion/levantamiento")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(java.util.Map.of("reason", tooLong))))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertThat(invalidResponse.getResponse().getContentAsString()).doesNotContain(tooLong);
        assertThat(sanctionRepository.existsByAccount_IdAndActiveTrue(target.getId())).isTrue();
        mockMvc.perform(post("/admin/cuentas/" + target.getId() + "/sancion/levantamiento")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/admin/cuentas/" + target.getId() + "/sancion/levantamiento")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(java.util.Map.of("reason", "🙂".repeat(500)))))
                .andExpect(status().isNoContent());
        assertThat(sanctionRepository.existsByAccount_IdAndActiveTrue(target.getId())).isFalse();
    }

    @ParameterizedTest
    @EnumSource(ModerationReason.class)
    void everyConfiguredReasonIsAcceptedAndCreationReturnsOnlyIdAndStatus(ModerationReason reason) throws Exception {
        String description = reason == ModerationReason.OTROS ? "Descripción adicional" : null;
        MvcResult result = mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody("PERSON", target.getId(), null, reason.name(), description)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        assertThat(fieldNames(body)).containsExactlyInAnyOrder("id", "status");
        assertThat(reportRepository.count()).isEqualTo(reportsBefore + 1);
    }

    @Test
    void adminPersonDecisionBlocksAccountRevokesSessionsAndCanLiftWithAudit() throws Exception {
        UUID reportId = createPersonReport();
        String rawToken = "rf23-session-token-012345678901234567890123";
        assertThat(rawToken.length()).isBetween(40, 64);
        jdbcTemplate.update("INSERT INTO account_session (session_hash, account_id, created_at, last_access_at, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?)", TokenHasher.sha256(rawToken), target.getId(), now(), now(), now().plusHours(1));

        mockMvc.perform(get("/admin/reportes").with(user(administrator.getEmailNormalized()).roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[?(@.id == '" + reportId + "')].targetName")
                        .value(org.hamcrest.Matchers.hasItem("Persona objetivo")));

        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"CONFIRMED_VIOLATION\",\"reason\":\"Revisión confirmada\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"CONFIRMED_VIOLATION\",\"reason\":\"Revisión confirmada\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"CONFIRMED_VIOLATION\",\"reason\":\"Revisión confirmada\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED_VIOLATION"))
                .andExpect(jsonPath("$.decision").value("CONFIRMED_VIOLATION"));

        Account refreshed = accountRepository.findById(target.getId()).orElseThrow();
        assertThat(refreshed.isModerationBlocked()).isTrue();
        assertThat(refreshed.isEligibleForAccess()).isFalse();
        assertThat(sanctionRepository.existsByAccount_IdAndActiveTrue(target.getId())).isTrue();
        mockMvc.perform(post("/login").with(csrf())
                        .param("username", target.getEmailNormalized())
                        .param("password", "ClavePrueba2026!")
                        .param("accountType", "PERSON"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl("/login?error"));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM account_session WHERE account_id = ?",
                Integer.class, target.getId())).isZero();
        mockMvc.perform(get("/perfil").cookie(new Cookie("ENTRENOS_AUTH", rawToken)))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(post("/admin/cuentas/" + target.getId() + "/sancion/levantamiento")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Se corrigió el error de revisión\"}"))
                .andExpect(status().isNoContent());
        refreshed = accountRepository.findById(target.getId()).orElseThrow();
        assertThat(refreshed.isModerationBlocked()).isFalse();
        assertThat(refreshed.isEligibleForAccess()).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM account_session WHERE account_id = ?",
                Integer.class, target.getId())).isZero();
        mockMvc.perform(get("/cuenta/acceso").cookie(new Cookie("ENTRENOS_AUTH", rawToken)))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void sanctionBlocksProfileSavedActivityAndPasswordRecoveryOperations() throws Exception {
        Activity savedActivity = saveActivity(other);
        savedActivityService.saveActivity(target.getEmailNormalized(), savedActivity.getId());
        String resetToken = "rf23-reset-token-012345678901234567890";
        String originalPasswordHash = target.getPasswordHash();
        accountTokenRepository.saveAndFlush(new AccountToken(target, TokenPurpose.PASSWORD_RESET,
                TokenHasher.sha256(resetToken), now(), now().plusMinutes(30)));

        UUID reportId = createPersonReport();
        moderationService.decide(administrator.getEmailNormalized(), reportId,
                ModerationDecision.CONFIRMED_VIOLATION, "Infracción confirmada");

        assertThatThrownBy(() -> personProfileService.getOwnProfile(target.getEmailNormalized()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(() -> savedActivityService.getOwnSavedActivities(target.getEmailNormalized()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(() -> savedActivityService.saveActivity(target.getEmailNormalized(), savedActivity.getId()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(() -> savedActivityService.removeSavedActivity(target.getEmailNormalized(), savedActivity.getId()))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        assertThat(passwordResetService.isUsable(resetToken)).isFalse();
        int tokenCountBeforeRecoveryRequest = jdbcTemplate.queryForObject(
                "select count(*) from account_token where account_id = ? and purpose = 'PASSWORD_RESET'",
                Integer.class, target.getId());
        MvcResult unknownReset = mockMvc.perform(post("/recuperar-contrasena").with(csrf())
                        .param("email", "no-existe-rf23@example.test"))
                .andExpect(status().isOk()).andReturn();
        MvcResult sanctionedReset = mockMvc.perform(post("/recuperar-contrasena").with(csrf())
                        .param("email", target.getEmailNormalized()))
                .andExpect(status().isOk()).andReturn();
        assertThat(sanctionedReset.getResponse().getContentAsString())
                .isEqualTo(unknownReset.getResponse().getContentAsString());
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from account_token where account_id = ? and purpose = 'PASSWORD_RESET'",
                Integer.class, target.getId())).isEqualTo(tokenCountBeforeRecoveryRequest);
        assertThatThrownBy(() -> passwordResetService.resetPassword(resetToken, "clave-nueva-segura"))
                .isInstanceOf(InvalidPasswordResetTokenException.class);
        assertThat(accountRepository.findById(target.getId()).orElseThrow().getPasswordHash())
                .isEqualTo(originalPasswordHash);
    }

    @Test
    void activityViolationCancelsConfirmedEnrollmentsAndCreatesDurableNoticesOnce() throws Exception {
        Activity activity = activityRepository.saveAndFlush(new Activity(other, "Actividad próxima", "Socialización",
                "Texto de prueba", now().plusHours(12), 60, 10, "Temuco", Set.of(), now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(reporter, activity, now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(target, activity, now()));
        UUID reportId = createActivityReport(activity);

        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"CONFIRMED_VIOLATION\",\"reason\":\"Actividad revisada\"}"))
                .andExpect(status().isOk());

        assertThat(activityRepository.findById(activity.getId()).orElseThrow().getStatus().name())
                .isEqualTo("CANCELLED");
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(reporter.getId(), activity.getId())
                .orElseThrow().getStatus()).isEqualTo(ActivityEnrollmentStatus.CANCELLED);
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(target.getId(), activity.getId())
                .orElseThrow().getStatus()).isEqualTo(ActivityEnrollmentStatus.CANCELLED);
        assertThat(noticeRepository.countByActivityId(activity.getId())).isEqualTo(2);
        assertThat(reportRepository.findById(reportId).orElseThrow().getStatus())
                .isEqualTo(ModerationReportStatus.CONFIRMED_VIOLATION);

        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"CONFIRMED_VIOLATION\",\"reason\":\"Repetición\"}"))
                .andExpect(status().isConflict());
        assertThat(noticeRepository.countByActivityId(activity.getId())).isEqualTo(2);
    }

    @Test
    void organizationViolationRevokesVerificationWithoutSuspendingAccountAndUsesOutbox() throws Exception {
        Account organization = saveOrganization();
        Activity activity = saveActivity(organization);
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(reporter, activity, now()));
        UUID reportId = createReport("ORGANIZATION", organization.getId(), null, "INCUMPLIMIENTO_DE_NORMAS", null);

        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"CONFIRMED_VIOLATION\",\"reason\":\"Verificación revisada\"}"))
                .andExpect(status().isOk());

        assertThat(organizationProfileRepository.findById(organization.getId()).orElseThrow().getVerificationState())
                .isEqualTo(OrganizationVerificationState.REVOKED);
        assertThat(accountRepository.findById(organization.getId()).orElseThrow().isEligibleForAccess()).isTrue();
        assertThat(activityRepository.findById(activity.getId()).orElseThrow().getStatus().name()).isEqualTo("CANCELLED");
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(reporter.getId(), activity.getId())
                .orElseThrow().getStatus()).isEqualTo(ActivityEnrollmentStatus.CANCELLED);
        assertThat(noticeRepository.countByActivityId(activity.getId())).isEqualTo(1);
        assertThat(revocationRepository.findByOrganizationIdOrderByRevokedAtDesc(organization.getId())).hasSize(1);
    }

    @Test
    void noViolationDecisionDoesNotApplyConsequenceAndReportResponsesExcludeEmail() throws Exception {
        UUID reportId = createPersonReport();
        MvcResult created = mockMvc.perform(get("/admin/reportes")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN")))
                .andExpect(status().isOk()).andReturn();
        JsonNode json = objectMapper.readTree(created.getResponse().getContentAsByteArray());
        assertThat(json.get(0).has("email")).isFalse();
        assertThat(json.get(0).has("supportNeeds")).isFalse();

        mockMvc.perform(post("/admin/reportes/" + reportId + "/decision")
                        .with(user(administrator.getEmailNormalized()).roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"NO_VIOLATION\",\"reason\":\"No se confirmó\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_VIOLATION"))
                .andExpect(jsonPath("$.decision").value("NO_VIOLATION"));
        assertThat(accountRepository.findById(target.getId()).orElseThrow().isModerationBlocked()).isFalse();
        assertThat(sanctionRepository.existsByAccount_IdAndActiveTrue(target.getId())).isFalse();
    }

    @Test
    void flywayAppliesV1ThroughV21WithoutChangingEarlierVersions() {
        List<String> versions = jdbcTemplate.queryForList("""
                select version from flyway_schema_history
                where success = true and version is not null order by installed_rank
                """, String.class);
        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
                "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.columns
                where lower(table_name) = 'account' and lower(column_name) = 'moderation_blocked'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.tables
                where lower(table_name) in ('moderation_report', 'moderation_person_sanction')
                """, Integer.class)).isEqualTo(2);
    }

    @Test
    void concurrentDecisionsResolveOneReportAndCreateOnlyOneActiveSanction() throws Exception {
        UUID reportId = createPersonReport();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> confirmWhenReleased(reportId, ready, start));
            Future<Boolean> second = executor.submit(() -> confirmWhenReleased(reportId, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int successful = (first.get(10, TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(10, TimeUnit.SECONDS) ? 1 : 0);
            assertThat(successful).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
        assertThat(reportRepository.findById(reportId).orElseThrow().getStatus())
                .isEqualTo(ModerationReportStatus.CONFIRMED_VIOLATION);
        assertThat(sanctionRepository.existsByAccount_IdAndActiveTrue(target.getId())).isTrue();
        assertThat(jdbcTemplate.queryForObject("select count(*) from moderation_person_sanction where account_id = ? and active = true",
                Integer.class, target.getId())).isEqualTo(1);
    }

    private boolean confirmWhenReleased(UUID reportId, CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        try {
            if (!start.await(5, TimeUnit.SECONDS)) return false;
            moderationService.decide(administrator.getEmailNormalized(), reportId,
                    ModerationDecision.CONFIRMED_VIOLATION, "Revisión concurrente");
            return true;
        } catch (org.springframework.web.server.ResponseStatusException conflict) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private boolean blockWhenReleased(String ownerEmail, UUID targetId,
                                      CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        try {
            if (!start.await(5, TimeUnit.SECONDS)) return false;
            blockService.block(ownerEmail, targetId);
            return true;
        } catch (RuntimeException failure) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private UUID createPersonReport() throws Exception {
        return createReport("PERSON", target.getId(), null, "ACOSO_O_INTIMIDACION", null);
    }

    private UUID createActivityReport(Activity activity) throws Exception {
        return createReport("ACTIVITY", null, activity.getId(), "CONTENIDO_INAPROPIADO", null);
    }

    private UUID createReport(String targetType, UUID targetAccountId, UUID targetActivityId,
                              String reason, String otherDescription) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/reports")
                        .with(user(reporter.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(reportBody(targetType, targetAccountId, targetActivityId, reason, otherDescription)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        assertThat(fieldNames(body)).containsExactlyInAnyOrder("id", "status");
        return UUID.fromString(body.get("id").asText());
    }

    private byte[] reportBody(String targetType, UUID targetAccountId, UUID targetActivityId,
                              String reason, String otherDescription) throws Exception {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("targetType", targetType);
        if (targetAccountId != null) body.put("targetAccountId", targetAccountId);
        if (targetActivityId != null) body.put("targetActivityId", targetActivityId);
        body.put("reason", reason);
        if (otherDescription != null) body.put("otherDescription", otherDescription);
        return objectMapper.writeValueAsBytes(body);
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private Account savePerson(String displayName) {
        Account account = Account.pendingPerson(uniqueEmail(), passwordHash, now());
        account.markEmailVerified(now());
        account.applyAdminDecision(ReviewDecision.APPROVE, now());
        accountRepository.saveAndFlush(account);
        account.attachPersonProfile(new PersonProfile(displayName, 1980, null, "Temuco", Set.of(), TextSize.STANDARD, "privado"));
        return accountRepository.saveAndFlush(account);
    }

    private Account saveOrganization() {
        Account organization = Account.pendingOrganization(uniqueEmail(), passwordHash, now());
        organization.applyOrganizationDecision(ReviewDecision.APPROVE);
        organization = accountRepository.saveAndFlush(organization);
        organizationProfileRepository.saveAndFlush(new OrganizationProfile(organization.getId(), "Organización RF23",
                UUID.randomUUID().toString().replace("-", "").substring(0, 11), organization.getEmailNormalized(),
                "Salud", "Responsable prueba", OrganizationVerificationState.VERIFIED));
        return accountRepository.saveAndFlush(organization);
    }

    private Activity saveActivity(Account creator) {
        return activityRepository.saveAndFlush(new Activity(creator, "Actividad RF23", "Socialización",
                "Texto de prueba", now().plusDays(3), 60, 10, "Temuco", Set.of(), now()));
    }

    private OffsetDateTime now() { return OffsetDateTime.now(clock); }
    private static String uniqueEmail() { return UUID.randomUUID() + "@ejemplo.cl"; }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {
        @Bean @Primary MutableClock rf23Clock() { return new MutableClock(new AtomicReference<>(BASE), ZoneOffset.UTC); }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;
        private final ZoneId zone;
        MutableClock(AtomicReference<Instant> current, ZoneId zone) { this.current = current; this.zone = zone; }
        void setInstant(Instant instant) { current.set(instant); }
        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return new MutableClock(current, zone); }
        @Override public Instant instant() { return current.get(); }
    }
}
