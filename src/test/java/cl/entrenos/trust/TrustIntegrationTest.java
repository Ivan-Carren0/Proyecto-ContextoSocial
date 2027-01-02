package cl.entrenos.trust;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.TokenHasher;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.trust.service.TrustService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.http.MediaType;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TrustIntegrationTest.TrustClockConfiguration.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:rf19-trust-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "entrenos.access.rate-limit.max-attempts=5"
})
class TrustIntegrationTest {

    private static final Instant BASE =
            Instant.parse("2026-12-31T12:00:00Z");

    private static final String PASSWORD = "ClavePrueba2026!";
    private static final String INVITATIONS = "/api/trust/invitations";
    private static final String RELATIONSHIPS = "/api/trust/relationships";
    private static final String PRIVATE_SUPPORT = "Necesidad privada de prueba";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private ActivityRepository activityRepository;

    @Autowired
    private ActivityEnrollmentRepository enrollmentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TrustService trustService;

    @Autowired
    private cl.entrenos.trust.persistence.FriendshipRepository friendshipRepository;

    @Autowired
    private cl.entrenos.trust.persistence.AccountBlockRepository accountBlockRepository;

    @Autowired
    private MutableClock clock;

    @MockitoBean
    private JavaMailSender mailSender;

    private final AtomicReference<SimpleMailMessage> lastMail =
            new AtomicReference<>();

    private Account owner;
    private Account trustedPerson;
    private Account outsider;

    @BeforeEach
    void setUp() {
        clock.setInstant(BASE);

        lastMail.set(null);

        configureSuccessfulMail();

        owner = createPerson("Titular", randomEmail());
        trustedPerson = createPerson("Persona de confianza", randomEmail());
        outsider = createPerson("Persona externa", randomEmail());
    }

    @Test
    void flywayAppliesV1ThroughV21AndCreatesTrustAndEmergencyTables() {

        List<String> versions = jdbcTemplate.queryForList("""
                SELECT version
                FROM flyway_schema_history
                WHERE success = true
                  AND version IS NOT NULL
                ORDER BY installed_rank
                """, String.class);

        assertThat(versions).containsExactly(
                "1", "2", "3", "4", "5", "6", "7", "8",
                "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21"
        );

        Integer tables = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.tables
                WHERE lower(table_name) IN (
                    'trust_invitation',
                    'trust_relationship',
                'trust_permission',
                'friendship',
                    'account_block',
                    'emergency_alert',
                    'emergency_alert_delivery'
                )
                """, Integer.class);

        assertThat(tables).isEqualTo(7);
    }

    @Test
    void invitationStoresOnlyTokenHashAndRequiresCorrectRecipient()
            throws Exception {

        Invitation invitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        String storedHash = jdbcTemplate.queryForObject("""
                SELECT token_hash
                FROM trust_invitation
                WHERE id = ?
                """, String.class, invitation.id());

        assertThat(storedHash)
                .isEqualTo(TokenHasher.sha256(invitation.token()))
                .isNotEqualTo(invitation.token());

        mockMvc.perform(
                get(INVITATIONS + "/" + invitation.token())
        ).andExpect(status().isUnauthorized());

        mockMvc.perform(
                get(INVITATIONS + "/" + invitation.token())
                        .with(user(outsider.getEmailNormalized())
                                .roles("PERSON"))
        ).andExpect(status().isNotFound());

        mockMvc.perform(
                get(INVITATIONS + "/" + invitation.token())
                        .with(user(trustedPerson.getEmailNormalized())
                                .roles("PERSON"))
        ).andExpect(status().isOk());

        decision(outsider, invitation, "ACCEPT")
                .andExpect(status().isNotFound());

        trustedView(trustedPerson, owner, "PUBLIC_PROFILES")
                .andExpect(status().isForbidden());
    }

    @Test
    void invitedPersonCanRegisterBeforeAccepting()
            throws Exception {

        String email = randomEmail();

        Invitation invitation = invite(owner, email);

        Account newlyRegistered = createPerson("Persona nueva", email);

        decision(newlyRegistered, invitation, "ACCEPT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ACCEPTED"))
                .andExpect(jsonPath("$.relationshipId").exists());

        trustedView(newlyRegistered, owner, "PUBLIC_PROFILES")
                .andExpect(status().isForbidden());
    }

    @Test
    void acceptanceGrantsNoPermissionsUntilOwnerAuthorizesThem()
            throws Exception {

        Invitation invitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        UUID relationshipId = accept(trustedPerson, invitation);

        trustedView(trustedPerson, owner, "PUBLIC_PROFILES")
                .andExpect(status().isForbidden());

        trustedView(
                trustedPerson, owner, "ACTIVITIES_AND_ENROLLMENTS"
        ).andExpect(status().isForbidden());

        permissions(
                trustedPerson,
                relationshipId,
                "PUBLIC_PROFILES"
        ).andExpect(status().isForbidden());

        permissions(
                owner,
                relationshipId,
                "PUBLIC_PROFILES"
        ).andExpect(status().is2xxSuccessful());

        trustedView(trustedPerson, owner, "PUBLIC_PROFILES")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Titular"))
                .andExpect(jsonPath("$.supportNeeds").doesNotExist());

        trustedView(
                trustedPerson, owner, "ACTIVITIES_AND_ENROLLMENTS"
        ).andExpect(status().isForbidden());

        trustedView(outsider, owner, "PUBLIC_PROFILES")
                .andExpect(status().isForbidden());

        decision(trustedPerson, invitation, "ACCEPT")
                .andExpect(status().isNotFound());
    }

    @Test
    void limitsEmergencyAlertPermissionToTenActiveRelationshipsAndReleasesSlots()
            throws Exception {

        List<UUID> relationshipIds = new java.util.ArrayList<>();
        for (int index = 1; index <= 11; index++) {
            if (index == 6 || index == 11) {
                clock.setInstant(clock.instant().plus(16, ChronoUnit.MINUTES));
            }

            Account recipient = createPerson("Contacto SOS " + index, randomEmail());
            Invitation invitation = invite(owner, recipient.getEmailNormalized());
            UUID relationshipId = accept(recipient, invitation);
            relationshipIds.add(relationshipId);

            if (index <= 10) {
                permissions(owner, relationshipId, "EMERGENCY_ALERTS")
                        .andExpect(status().isOk());
            } else {
                permissions(owner, relationshipId, "EMERGENCY_ALERTS")
                        .andExpect(status().isConflict());
            }
        }

        assertThat(activeEmergencyPermissionCount(owner)).isEqualTo(10);

        permissions(owner, relationshipIds.getFirst(),
                "EMERGENCY_ALERTS", "PUBLIC_PROFILES")
                .andExpect(status().isOk());
        assertThat(activeEmergencyPermissionCount(owner)).isEqualTo(10);

        permissions(owner, relationshipIds.getFirst(), "PUBLIC_PROFILES")
                .andExpect(status().isOk());
        assertThat(activeEmergencyPermissionCount(owner)).isEqualTo(9);

        permissions(owner, relationshipIds.getLast(), "EMERGENCY_ALERTS")
                .andExpect(status().isOk());
        assertThat(activeEmergencyPermissionCount(owner)).isEqualTo(10);
    }

    private long activeEmergencyPermissionCount(Account account) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM trust_permission permission
                JOIN trust_relationship relationship
                  ON relationship.id = permission.relationship_id
                WHERE relationship.owner_account_id = ?
                  AND relationship.state = 'ACTIVE'
                  AND permission.category = 'EMERGENCY_ALERTS'
                """, Long.class, account.getId());
    }

    @Test
    void authorizedTrustedPersonCanReadActivitiesAndEnrollments()
            throws Exception {

        Activity ownActivity = createActivity(
                owner, "Actividad propia"
        );

        Activity otherActivity = createActivity(
                outsider, "Actividad inscrita"
        );

        enrollmentRepository.saveAndFlush(
                new ActivityEnrollment(owner, otherActivity, now())
        );

        Invitation invitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        UUID relationshipId = accept(trustedPerson, invitation);

        permissions(
                owner,
                relationshipId,
                "ACTIVITIES_AND_ENROLLMENTS"
        ).andExpect(status().is2xxSuccessful());

        MvcResult result = trustedView(
                trustedPerson, owner, "ACTIVITIES_AND_ENROLLMENTS"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdActivities[0].id")
                        .value(ownActivity.getId().toString()))
                .andExpect(jsonPath("$.enrollments[0].activity.id")
                        .value(otherActivity.getId().toString()))
                .andExpect(jsonPath("$.enrollments[0].status")
                        .value("CONFIRMED"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .doesNotContain(PRIVATE_SUPPORT)
                .doesNotContain("Ubicacion privada de prueba");

        trustedView(trustedPerson, owner, "PUBLIC_PROFILES")
                .andExpect(status().isForbidden());
    }

    @Test
    void revokedRelationshipImmediatelyLosesAccess()
            throws Exception {

        Invitation invitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        UUID relationshipId = accept(trustedPerson, invitation);

        permissions(
                owner,
                relationshipId,
                "PUBLIC_PROFILES"
        ).andExpect(status().is2xxSuccessful());

        mockMvc.perform(
                delete(RELATIONSHIPS + "/" + relationshipId)
                        .with(user(outsider.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
        ).andExpect(status().isForbidden());

        mockMvc.perform(
                delete(RELATIONSHIPS + "/" + relationshipId)
                        .with(user(owner.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
        ).andExpect(status().isNoContent());

        trustedView(trustedPerson, owner, "PUBLIC_PROFILES")
                .andExpect(status().isForbidden());

        assertThat(jdbcTemplate.queryForObject("""
                SELECT state
                FROM trust_relationship
                WHERE id = ?
                """, String.class, relationshipId))
                .isEqualTo("REVOKED");

        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM trust_permission
                WHERE relationship_id = ?
                """, Integer.class, relationshipId))
                .isZero();

        Invitation newInvitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        accept(trustedPerson, newInvitation);

        trustedView(trustedPerson, owner, "PUBLIC_PROFILES")
                .andExpect(status().isForbidden());
    }

    @Test
    void declinedInvitationCannotBeReused()
            throws Exception {

        Invitation invitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        decision(trustedPerson, invitation, "DECLINE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("DECLINED"));

        decision(trustedPerson, invitation, "ACCEPT")
                .andExpect(status().isNotFound());

        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM trust_relationship
                WHERE invitation_id = ?
                """, Integer.class, invitation.id()))
                .isZero();
    }

    @Test
    void invitationExpiresExactlyAfterSevenDays()
            throws Exception {

        Invitation invitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        clock.setInstant(
                BASE.plus(7, ChronoUnit.DAYS).minusSeconds(1)
        );

        mockMvc.perform(
                get(INVITATIONS + "/" + invitation.token())
                        .with(user(trustedPerson.getEmailNormalized())
                                .roles("PERSON"))
        ).andExpect(status().isOk());

        clock.setInstant(BASE.plus(7, ChronoUnit.DAYS));

        mockMvc.perform(
                get(INVITATIONS + "/" + invitation.token())
                        .with(user(trustedPerson.getEmailNormalized())
                                .roles("PERSON"))
        ).andExpect(status().isNotFound());

        decision(trustedPerson, invitation, "ACCEPT")
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        get(INVITATIONS)
                                .with(user(owner.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].state").value("EXPIRED"));
    }

    @Test
    void resendingInvalidatesOldTokenWithoutExtendingExpiration()
            throws Exception {

        Invitation original = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        clock.setInstant(BASE.plus(1, ChronoUnit.DAYS));

        Invitation replacement = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        assertThat(replacement.id()).isEqualTo(original.id());
        assertThat(replacement.token()).isNotEqualTo(original.token());

        assertThat(replacement.expiresAt())
                .isEqualTo(original.expiresAt());

        decision(trustedPerson, original, "ACCEPT")
                .andExpect(status().isNotFound());

        decision(trustedPerson, replacement, "ACCEPT")
                .andExpect(status().isOk());
    }

    @Test
    void mailFailureCanBeRetriedWithoutDuplicatingInvitation()
            throws Exception {

        doThrow(new MailSendException("SMTP no disponible"))
                .when(mailSender)
                .send(any(SimpleMailMessage.class));

        MvcResult failed = invitationRequest(
                owner, trustedPerson.getEmailNormalized()
        )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deliveryConfirmed").value(false))
                .andReturn();

        JsonNode response = objectMapper.readTree(
                failed.getResponse().getContentAsString()
        );

        UUID originalId = UUID.fromString(
                response.path("invitation").path("id").asText()
        );

        configureSuccessfulMail();

        Invitation retry = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        assertThat(retry.id()).isEqualTo(originalId);

        decision(trustedPerson, retry, "ACCEPT")
                .andExpect(status().isOk());
    }

    @Test
    void invitationRateLimitPreventsExcessiveSending()
            throws Exception {

        for (int i = 0; i < 5; i++) {
            invite(owner, randomEmail());
        }

        invitationRequest(owner, randomEmail())
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void anonymousUsersAndOrganizationsCannotInvite()
            throws Exception {

        mockMvc.perform(
                post(INVITATIONS)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invitationBody(randomEmail()))
        ).andExpect(status().isUnauthorized());

        Account organization = Account.pendingOrganization(
                randomEmail(),
                passwordEncoder.encode(PASSWORD),
                now()
        );

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE
        );

        organization = accountRepository.saveAndFlush(organization);

        mockMvc.perform(
                post(INVITATIONS)
                        .with(user(organization.getEmailNormalized())
                                .roles("ORGANIZATION"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invitationBody(randomEmail()))
        ).andExpect(status().isForbidden());
    }

    @Test
    void authorizedRelationshipCategoriesReturnEmptyWhenNoDataExists()
            throws Exception {

        Invitation invitation = invite(
                owner, trustedPerson.getEmailNormalized()
        );

        UUID relationshipId = accept(trustedPerson, invitation);

        trustedView(trustedPerson, owner, "FRIENDSHIPS")
                .andExpect(status().isForbidden());

        trustedView(trustedPerson, owner, "BLOCKED_USERS")
                .andExpect(status().isForbidden());

        permissions(
                owner,
                relationshipId,
                "FRIENDSHIPS",
                "BLOCKED_USERS"
        ).andExpect(status().is2xxSuccessful());

        trustedView(trustedPerson, owner, "FRIENDSHIPS")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        trustedView(trustedPerson, owner, "BLOCKED_USERS")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void revokedRelationshipDeniesFriendshipAndBlockReads() throws Exception {
        Invitation invitation = invite(owner, trustedPerson.getEmailNormalized());
        UUID relationshipId = accept(trustedPerson, invitation);
        permissions(owner, relationshipId, "FRIENDSHIPS", "BLOCKED_USERS")
                .andExpect(status().is2xxSuccessful());

        mockMvc.perform(delete(RELATIONSHIPS + "/" + relationshipId)
                        .with(user(owner.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isNoContent());

        trustedView(trustedPerson, owner, "FRIENDSHIPS")
                .andExpect(status().isForbidden());
        trustedView(trustedPerson, owner, "BLOCKED_USERS")
                .andExpect(status().isForbidden());
    }

    @Test
    void ineligibleOrganizationCannotReadRelationshipCategories() throws Exception {
        Invitation invitation = invite(owner, trustedPerson.getEmailNormalized());
        UUID relationshipId = accept(trustedPerson, invitation);
        permissions(owner, relationshipId, "FRIENDSHIPS", "BLOCKED_USERS")
                .andExpect(status().is2xxSuccessful());

        Account organization = Account.pendingOrganization(
                randomEmail(),
                passwordEncoder.encode(PASSWORD),
                now());
        accountRepository.saveAndFlush(organization);

        trustedView(organization, owner, "FRIENDSHIPS")
                .andExpect(status().isForbidden());
        trustedView(organization, owner, "BLOCKED_USERS")
                .andExpect(status().isForbidden());
    }

    @Test
    void authorizedRelationshipCategoriesReturnOnlyMinimalData() throws Exception {
        Invitation invitation = invite(owner, trustedPerson.getEmailNormalized());
        UUID relationshipId = accept(trustedPerson, invitation);
        permissions(owner, relationshipId, "FRIENDSHIPS", "BLOCKED_USERS")
                .andExpect(status().is2xxSuccessful());

        java.time.OffsetDateTime now = java.time.OffsetDateTime.ofInstant(
                BASE,
                java.time.ZoneOffset.UTC
        );
        cl.entrenos.trust.domain.Friendship friendship =
                cl.entrenos.trust.domain.Friendship.request(owner, outsider, now);
        friendship.accept(outsider, now.plusSeconds(1));
        friendshipRepository.saveAndFlush(friendship);
        accountBlockRepository.saveAndFlush(
                cl.entrenos.trust.domain.AccountBlock.block(owner, outsider, now)
        );

        trustedView(trustedPerson, owner, "FRIENDSHIPS")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].accountId").value(outsider.getId().toString()))
                .andExpect(jsonPath("$[0].displayName").value(outsider.getPersonProfile().getDisplayName()))
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].supportNeeds").doesNotExist());

        trustedView(trustedPerson, owner, "BLOCKED_USERS")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].accountId").value(outsider.getId().toString()))
                .andExpect(jsonPath("$[0].displayName").value(outsider.getPersonProfile().getDisplayName()))
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].supportNeeds").doesNotExist());
    }

    @Test
    @DirtiesContext(
            methodMode = DirtiesContext.MethodMode.BEFORE_METHOD
    )
    void invitationFormRequiresRealCsrfToken()
            throws Exception {

        var invitation = trustService.createInvitation(
                owner.getEmailNormalized(),
                new TrustService.InvitationCommand(
                        "Persona de confianza",
                        trustedPerson.getEmailNormalized(),
                        "Familiar"
                )
        );

        String token = extractInvitationToken();

        MvcResult loginPage = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCsrfCookie = loginPage.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(loginCsrfCookie).isNotNull();

        String loginCsrf = extractCsrfToken(
                loginPage.getResponse().getContentAsString()
        );

        MvcResult loginResult = mockMvc.perform(
                        post("/login")
                                .cookie(loginCsrfCookie)
                                .param("_csrf", loginCsrf)
                                .param("username",
                                        trustedPerson.getEmailNormalized())
                                .param("password", PASSWORD)
                                .param("accountType", "PERSON")
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cuenta/acceso"))
                .andReturn();

        Cookie authCookie = loginResult.getResponse()
                .getCookie("ENTRENOS_AUTH");

        assertThat(authCookie).isNotNull();

        MvcResult form = mockMvc.perform(
                        get("/trust/invitations/" + token)
                                .cookie(authCookie)
                )
                .andExpect(status().isOk())
                .andExpect(view().name("trust/invitation"))
                .andReturn();

        Cookie csrfCookie = form.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(csrfCookie).isNotNull();

        String formCsrf = extractCsrfToken(
                form.getResponse().getContentAsString()
        );

        String decisionUrl =
                "/trust/invitations/"
                        + invitation.invitation().id()
                        + "/decision";

        mockMvc.perform(
                post(decisionUrl)
                        .cookie(authCookie, csrfCookie)
                        .param("token", token)
                        .param("decision", "ACCEPT")
        ).andExpect(status().isForbidden());

        mockMvc.perform(
                post(decisionUrl)
                        .cookie(authCookie, csrfCookie)
                        .param("_csrf", formCsrf)
                        .param("token", token)
                        .param("decision", "ACCEPT")
        ).andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForObject("""
                SELECT state
                FROM trust_invitation
                WHERE id = ?
                """, String.class, invitation.invitation().id()))
                .isEqualTo("ACCEPTED");
    }

    private Account createPerson(String name, String email) {

        Account account = Account.pendingPerson(
                email,
                passwordEncoder.encode(PASSWORD),
                now()
        );

        account.attachPersonProfile(
                new PersonProfile(
                        name,
                        1980,
                        "Conocer personas",
                        "Temuco",
                        Set.of("Lectura"),
                        TextSize.STANDARD,
                        PRIVATE_SUPPORT
                )
        );

        account.applyAdminDecision(
                ReviewDecision.APPROVE, now()
        );

        account.markEmailVerified(now());

        return accountRepository.saveAndFlush(account);
    }

    private Activity createActivity(Account creator, String title) {

        return activityRepository.saveAndFlush(
                new Activity(
                        creator,
                        title,
                        "Socialización",
                        null,
                        now().plusDays(2),
                        60,
                        10,
                        "Ubicacion privada de prueba",
                        Set.of(),
                        now()
                )
        );
    }

    private Invitation invite(Account sender, String email)
            throws Exception {

        MvcResult result = invitationRequest(sender, email)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deliveryConfirmed").value(true))
                .andReturn();

        JsonNode invitation = objectMapper.readTree(
                result.getResponse().getContentAsString()
        ).path("invitation");

        String token = extractInvitationToken();

        assertThat(result.getResponse()
                .getContentAsString()
                .contains(token)).isFalse();

        return new Invitation(
                UUID.fromString(invitation.path("id").asText()),
                token,
                invitation.path("expiresAt").asText()
        );
    }

    private ResultActions invitationRequest(
            Account sender, String email
    ) throws Exception {

        return mockMvc.perform(
                post(INVITATIONS)
                        .with(user(sender.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invitationBody(email))
        );
    }

    private String invitationBody(String email) throws Exception {

        return objectMapper.writeValueAsString(
                Map.of(
                        "name", "Persona de confianza",
                        "email", email,
                        "relationship", "Familiar"
                )
        );
    }

    private ResultActions decision(
            Account requester,
            Invitation invitation,
            String decision
    ) throws Exception {

        return mockMvc.perform(
                post(INVITATIONS + "/" + invitation.id() + "/decision")
                        .with(user(requester.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of(
                                        "token", invitation.token(),
                                        "decision", decision
                                )
                        ))
        );
    }

    private UUID accept(Account recipient, Invitation invitation)
            throws Exception {

        MvcResult result = decision(recipient, invitation, "ACCEPT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ACCEPTED"))
                .andReturn();

        return UUID.fromString(
                objectMapper.readTree(
                        result.getResponse().getContentAsString()
                ).path("relationshipId").asText()
        );
    }

    private ResultActions permissions(
            Account requester,
            UUID relationshipId,
            String... categories
    ) throws Exception {

        return mockMvc.perform(
                patch(RELATIONSHIPS + "/" + relationshipId
                        + "/permissions")
                        .with(user(requester.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("permissions", List.of(categories))
                        ))
        );
    }

    private ResultActions trustedView(
            Account requester,
            Account target,
            String category
    ) throws Exception {

        return mockMvc.perform(
                get("/api/trusted-view/" + target.getId()
                        + "/" + category)
                        .with(user(requester.getEmailNormalized())
                                .roles("PERSON"))
        );
    }

    private void configureSuccessfulMail() {

        doAnswer(invocation -> {

            SimpleMailMessage message = invocation.getArgument(0);

            lastMail.set(new SimpleMailMessage(message));

            return null;

        }).when(mailSender).send(any(SimpleMailMessage.class));
    }

    private String extractInvitationToken() {

        assertThat(lastMail.get()).isNotNull();

        Matcher matcher = Pattern.compile(
                "/trust/invitations/([A-Za-z0-9_-]{43})"
        ).matcher(lastMail.get().getText());

        assertThat(matcher.find()).isTrue();

        return matcher.group(1);
    }

    private String extractCsrfToken(String html) {

        Matcher matcher = Pattern.compile(
                "name\\s*=\\s*\"_csrf\"\\s+value\\s*=\\s*\"([^\"]+)\""
        ).matcher(html);

        assertThat(matcher.find()).isTrue();

        return matcher.group(1);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(
                clock.instant(), ZoneOffset.UTC
        );
    }

    private String randomEmail() {
        return UUID.randomUUID() + "@ejemplo.cl";
    }

    private record Invitation(
            UUID id,
            String token,
            String expiresAt
    ) {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TrustClockConfiguration {

        @Bean
        @Primary
        MutableClock trustTestClock() {
            return new MutableClock(BASE);
        }
    }

    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        MutableClock(Instant instant) {
            this(new AtomicReference<>(instant), ZoneOffset.UTC);
        }

        private MutableClock(
                AtomicReference<Instant> current,
                ZoneId zone
        ) {
            this.current = current;
            this.zone = zone;
        }

        void setInstant(Instant instant) {
            current.set(instant);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(current, zone);
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
