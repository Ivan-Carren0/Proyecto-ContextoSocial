package cl.entrenos.account;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.OrganizationVerificationRevocationRepository;
import cl.entrenos.account.security.AccountUserDetailsService;
import cl.entrenos.account.service.OrganizationRegistrationService;
import cl.entrenos.account.service.OrganizationVerificationService;
import cl.entrenos.account.web.OrganizationRegistrationForm;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.ActivityCreationService;
import cl.entrenos.activity.service.CreateActivityCommand;
import cl.entrenos.activity.service.OrganizationActivitiesCancelledEvent;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@RecordApplicationEvents
class OrganizationVerificationTest {

    private static final String ADMIN_EMAIL = "admin-rf05@ejemplo.cl";
    private static final String ORGANIZATION_EMAIL = "org-rf05@ejemplo.cl";
    private static final String PASSWORD = "PruebaSegura123";

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private OrganizationProfileRepository profileRepository;

    @Autowired
    private OrganizationVerificationRevocationRepository revocationRepository;

    @Autowired
    private OrganizationRegistrationService registrationService;

    @Autowired
    private OrganizationVerificationService verificationService;

    @Autowired
    private ActivityCreationService activityCreationService;

    @Autowired
    private ActivityRepository activityRepository;

    @Autowired
    private AccountUserDetailsService userDetailsService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationEvents applicationEvents;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void setUp() {

        cleanDatabase();

        Account admin = Account.initialAdmin(
                ADMIN_EMAIL,
                passwordEncoder.encode(PASSWORD),
                OffsetDateTime.now()
        );

        accountRepository.saveAndFlush(admin);
    }

    @AfterEach
    void cleanDatabase() {

        jdbcTemplate.update(
                """
                DELETE FROM organization_verification_revocation
                WHERE admin_id IN (
                    SELECT id FROM account WHERE email_normalized = ?
                )
                """,
                ADMIN_EMAIL
        );

        jdbcTemplate.update(
                """
                DELETE FROM admin_account_review
                WHERE admin_id IN (
                    SELECT id FROM account WHERE email_normalized = ?
                )
                """,
                ADMIN_EMAIL
        );

        jdbcTemplate.update(
                "DELETE FROM account WHERE email_normalized IN (?, ?)",
                ADMIN_EMAIL,
                ORGANIZATION_EMAIL
        );
    }

    @Test
    @WithMockUser(username = ADMIN_EMAIL, roles = "ADMIN")
    void shouldShowOrganizationReviewPanel() throws Exception {

        registerOrganization();

        mockMvc.perform(get("/admin/organizaciones/revision"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/organization-review-queue"))
                .andExpect(model().attributeExists("pendingOrganizations"))
                .andExpect(model().attributeExists("verifiedOrganizations"));
    }

    @Test
    @WithMockUser(username = ADMIN_EMAIL, roles = "ADMIN")
    void organizationReviewQueueRendersCsrfTokenInEveryPostForm() throws Exception {

        UUID organizationId = registerOrganization();

        assertQueuePostFormsContainCsrfTokens(2);

        verificationService.reviewOrganization(
                organizationId,
                ADMIN_EMAIL,
                ReviewDecision.APPROVE,
                "Antecedentes correctos"
        );

        assertQueuePostFormsContainCsrfTokens(2);
    }

    @Test
    @WithMockUser(roles = "PERSON")
    void personCannotAccessOrganizationReviewPanel() throws Exception {

        mockMvc.perform(get("/admin/organizaciones/revision"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = ADMIN_EMAIL, roles = "ADMIN")
    void shouldApproveOrganizationFromPanel() throws Exception {

        UUID organizationId = registerOrganization();

        mockMvc.perform(
                        post("/admin/organizaciones/{id}/decision", organizationId)
                                .with(csrf())
                                .param("decision", "APPROVE")
                                .param("reason", "Antecedentes correctos")
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/organizaciones/revision"));

        Account account = accountRepository
                .findById(organizationId)
                .orElseThrow();

        assertThat(account.getStatus())
                .isEqualTo(AccountStatus.ACTIVE);

        assertThat(account.isAdminApproved()).isTrue();

        assertThat(profileRepository.findById(organizationId)
                .orElseThrow()
                .getVerificationState())
                .isEqualTo(OrganizationVerificationState.VERIFIED);

        Integer reviews = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM admin_account_review
                WHERE account_id = ?
                AND decision = 'APPROVE'
                """,
                Integer.class,
                organizationId
        );

        assertThat(reviews).isEqualTo(1);
    }

    @Test
    void approvedOrganizationCanAuthenticate() throws Exception {

        UUID organizationId = registerOrganization();

        verificationService.reviewOrganization(
                organizationId,
                ADMIN_EMAIL,
                ReviewDecision.APPROVE,
                "Antecedentes correctos"
        );

        MvcResult login = mockMvc.perform(
                        post("/login")
                                .with(csrf())
                                .param("username", ORGANIZATION_EMAIL)
                                .param("password", PASSWORD)
                                .param("accountType", "ORGANIZATION")
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cuenta/acceso"))
                .andReturn();

        Cookie sessionCookie = login.getResponse()
                .getCookie("ENTRENOS_AUTH");

        assertThat(sessionCookie).isNotNull();

        mockMvc.perform(
                        get("/cuenta/acceso").cookie(sessionCookie)
                )
                .andExpect(status().isOk());
    }

    @Test
    void shouldRejectOrganization() {

        UUID organizationId = registerOrganization();

        verificationService.reviewOrganization(
                organizationId,
                ADMIN_EMAIL,
                ReviewDecision.REJECT,
                "Información insuficiente"
        );

        Account account = accountRepository
                .findById(organizationId)
                .orElseThrow();

        assertThat(account.getStatus())
                .isEqualTo(AccountStatus.REJECTED);

        assertThat(profileRepository.findById(organizationId)
                .orElseThrow()
                .getVerificationState())
                .isEqualTo(OrganizationVerificationState.REJECTED);

        assertThatThrownBy(() ->
                userDetailsService.loadUserByUsername(ORGANIZATION_EMAIL))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void shouldRejectRepeatedApproval() {

        UUID organizationId = registerOrganization();

        verificationService.reviewOrganization(
                organizationId,
                ADMIN_EMAIL,
                ReviewDecision.APPROVE,
                "Primera aprobación"
        );

        assertThatThrownBy(() ->
                verificationService.reviewOrganization(
                        organizationId,
                        ADMIN_EMAIL,
                        ReviewDecision.APPROVE,
                        "Segunda aprobación"
                ))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRequireReviewReason() {

        UUID organizationId = registerOrganization();

        assertThatThrownBy(() ->
                verificationService.reviewOrganization(
                        organizationId,
                        ADMIN_EMAIL,
                        ReviewDecision.APPROVE,
                        ""
                ))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(accountRepository.findById(organizationId)
                .orElseThrow()
                .getStatus())
                .isEqualTo(AccountStatus.PENDING_REVIEW);
    }

    @Test
    void onlyAdministratorCanReviewOrganization() {

        UUID organizationId = registerOrganization();

        assertThatThrownBy(() ->
                verificationService.reviewOrganization(
                        organizationId,
                        ORGANIZATION_EMAIL,
                        ReviewDecision.APPROVE,
                        "Aprobación no autorizada"
                ))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void shouldRevokeVerificationAndCancelActiveActivities() {

        UUID organizationId = registerOrganization();

        verificationService.reviewOrganization(
                organizationId,
                ADMIN_EMAIL,
                ReviewDecision.APPROVE,
                "Antecedentes correctos"
        );

        Activity activity = activityCreationService.create(
                ORGANIZATION_EMAIL,
                new CreateActivityCommand(
                        "Actividad comunitaria",
                        "Socialización",
                        LocalDate.now(ZoneId.of("America/Santiago")).plusDays(3),
                        LocalTime.of(11, 30),
                        "Centro comunitario",
                        60,
                        20,
                        null,
                        null
                )
        );

        Account organization = accountRepository
                .findById(organizationId)
                .orElseThrow();

        OffsetDateTime now = OffsetDateTime.now();

        Activity pastActivity = activityRepository.saveAndFlush(
                new Activity(
                        organization,
                        "Actividad anterior",
                        "Socialización",
                        null,
                        now.minusDays(2),
                        60,
                        20,
                        "Centro comunitario",
                        Set.of(),
                        now.minusDays(3)
                )
        );

        int cancelledActivities =
                verificationService.revokeOrganization(
                        organizationId,
                        ADMIN_EMAIL,
                        "Incumplimiento de las normas"
                );

        assertThat(cancelledActivities).isEqualTo(1);

        List<OrganizationActivitiesCancelledEvent> cancellationEvents =
                applicationEvents.stream(OrganizationActivitiesCancelledEvent.class).toList();

        assertThat(cancellationEvents)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.organizationId()).isEqualTo(organizationId);
                    assertThat(event.activityIds()).containsExactly(activity.getId());
                });

        assertThat(profileRepository.findById(organizationId)
                .orElseThrow()
                .getVerificationState())
                .isEqualTo(OrganizationVerificationState.REVOKED);

        assertThat(accountRepository.findById(organizationId)
                .orElseThrow()
                .getStatus())
                .isEqualTo(AccountStatus.ACTIVE);

        assertThat(activityRepository.findById(activity.getId())
                .orElseThrow()
                .getStatus())
                .isEqualTo(ActivityStatus.CANCELLED);

        assertThat(activityRepository.findById(pastActivity.getId())
                .orElseThrow()
                .getStatus())
                .isEqualTo(ActivityStatus.PUBLISHED);

        assertThat(revocationRepository
                .findByOrganizationIdOrderByRevokedAtDesc(organizationId))
                .singleElement()
                .satisfies(revocation -> {

                    assertThat(revocation.getReason())
                            .isEqualTo("Incumplimiento de las normas");

                    assertThat(revocation.getAdminId())
                            .isEqualTo(accountRepository
                                    .findByEmailNormalized(ADMIN_EMAIL)
                                    .orElseThrow()
                                    .getId());
                });

        assertThat(userDetailsService.loadUserByUsername(ORGANIZATION_EMAIL))
                .isNotNull();

        assertThatThrownBy(() ->
                activityCreationService.requireAuthorizedCreator(
                        ORGANIZATION_EMAIL
                ))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void cannotRevokePendingOrganization() {

        UUID organizationId = registerOrganization();

        assertThatThrownBy(() ->
                verificationService.revokeOrganization(
                        organizationId,
                        ADMIN_EMAIL,
                        "Revocación incorrecta"
                ))
                .isInstanceOf(IllegalStateException.class);

        assertThat(profileRepository.findById(organizationId)
                .orElseThrow()
                .getVerificationState())
                .isEqualTo(OrganizationVerificationState.PENDING);
    }

    private UUID registerOrganization() {

        OrganizationRegistrationForm form =
                new OrganizationRegistrationForm();

        form.setLegalName("Organización RF-05");
        form.setRut("12345678-5");
        form.setEmail(ORGANIZATION_EMAIL);
        form.setPassword(PASSWORD);
        form.setOrgType("Salud");
        form.setResponsibleName("Responsable de prueba");

        return registrationService.register(form);
    }

    private void assertQueuePostFormsContainCsrfTokens(int expectedFormCount) throws Exception {

        String html = mockMvc.perform(get("/admin/organizaciones/revision"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        List<String> forms = Pattern.compile("(?is)<form\\b.*?</form>")
                .matcher(html)
                .results()
                .map(MatchResult::group)
                .toList();

        assertThat(forms).hasSize(expectedFormCount);
        assertThat(forms).allSatisfy(form -> {
            assertThat(form).contains("type=\"hidden\"");
            assertThat(form).contains("name=\"_csrf\"");
        });
    }
}
