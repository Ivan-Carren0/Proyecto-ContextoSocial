package cl.entrenos.emergency;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.LocationCoordinates;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.TokenHasher;
import cl.entrenos.emergency.domain.EmergencyAlertDeliveryStatus;
import cl.entrenos.emergency.domain.EmergencyAlertStatus;
import cl.entrenos.emergency.persistence.EmergencyAlertDeliveryRepository;
import cl.entrenos.emergency.persistence.EmergencyAlertRepository;
import cl.entrenos.emergency.service.EmergencyAlertDeliveryDispatcher;
import cl.entrenos.emergency.service.EmergencyAlertDeliveryTransactions;
import cl.entrenos.emergency.service.EmergencyAlertDeliveryBatchProcessor;
import cl.entrenos.jobs.DispatchBudget;
import cl.entrenos.trust.domain.TrustInvitation;
import cl.entrenos.trust.domain.TrustPermissionCategory;
import cl.entrenos.trust.domain.TrustRelationship;
import cl.entrenos.trust.persistence.TrustInvitationRepository;
import cl.entrenos.trust.persistence.TrustRelationshipRepository;
import cl.entrenos.trust.service.TrustService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(EmergencyAlertIntegrationTest.ClockConfiguration.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:rf24-emergency-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"
})
class EmergencyAlertIntegrationTest {
    private static final String ROUTE = "/api/emergency-alerts";
    private static final Instant BASE = Instant.parse("2027-01-02T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AccountRepository accountRepository;
    @Autowired private TrustInvitationRepository invitationRepository;
    @Autowired private TrustRelationshipRepository relationshipRepository;
    @Autowired private EmergencyAlertRepository alertRepository;
    @Autowired private EmergencyAlertDeliveryRepository deliveryRepository;
    @Autowired private TrustService trustService;
    @Autowired private EmergencyAlertDeliveryDispatcher dispatcher;
    @Autowired private EmergencyAlertDeliveryBatchProcessor batchProcessor;
    @Autowired private EmergencyAlertDeliveryTransactions deliveryTransactions;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private MutableClock clock;
    @Autowired private TestMailSender mailSender;

    @BeforeEach
    void setUp() {
        clock.setInstant(BASE);
        mailSender.reset();
    }

    @Test
    void migrationAppliesV1ThroughV21AndAllowsEmergencyPermission() {
        List<String> versions = jdbcTemplate.queryForList("""
                select version from flyway_schema_history
                where success = true and version is not null order by installed_rank
                """, String.class);
        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
                "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.tables
                where lower(table_name) in ('emergency_alert', 'emergency_alert_delivery')
                """, Integer.class)).isEqualTo(2);
    }

    @Test
    void noTrustedRecipientStillCreatesAlertAndImmediatelyOffersExplicitCallActions() throws Exception {
        Account owner = createPerson("Titular SOS");
        String key = UUID.randomUUID().toString();

        MvcResult result = activation(owner, key).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.hasTrustedRecipients").value(false))
                .andExpect(jsonPath("$.alert.state").value("NO_RESPONSE"))
                .andExpect(jsonPath("$.alert.callActionsAvailable").value(true))
                .andExpect(jsonPath("$.alert.callActions[0].href").value("tel:131"))
                .andExpect(jsonPath("$.alert.callActions[1].href").value("tel:132"))
                .andExpect(jsonPath("$.alert.callActions[2].href").value("tel:133"))
                .andReturn();
        UUID alertId = alertId(result);
        assertThat(alertRepository.findById(alertId)).isPresent();
        mockMvc.perform(get(ROUTE + "/" + alertId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void otherPermissionRevokedRelationshipAndPendingInvitationDoNotReceiveSos() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account friendshipOnly = createPerson("Solo amistad");
        Account revoked = createPerson("Vínculo revocado");
        Account pending = createPerson("Invitación pendiente");
        UUID friendshipRelation = addTrust(owner, friendshipOnly);
        trustService.updatePermissions(owner.getEmailNormalized(), friendshipRelation,
                Set.of(TrustPermissionCategory.FRIENDSHIPS));
        UUID revokedRelation = addTrust(owner, revoked);
        trustService.updatePermissions(owner.getEmailNormalized(), revokedRelation,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        trustService.revokeRelationship(owner.getEmailNormalized(), revokedRelation);
        addPendingInvitation(owner, pending);

        MvcResult result = activation(owner, UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasTrustedRecipients").value(false))
                .andExpect(jsonPath("$.alert.callActionsAvailable").value(true))
                .andReturn();
        UUID alertId = alertId(result);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId)).isEmpty();
        assertThat(mailSender.count()).isZero();
    }

    @Test
    void organizationAdminAndPendingPersonCannotActivateAndMutationRequiresCsrf() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account organization = createOrganization();
        Account admin = createAdmin();
        Account pendingPerson = createPendingPerson();
        for (Account account : List.of(organization, admin, pendingPerson)) {
            mockMvc.perform(post(ROUTE).header("Idempotency-Key", UUID.randomUUID().toString())
                            .with(user(account.getEmailNormalized()).roles(account.getAccountType().name())).with(csrf()))
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(post(ROUTE).header("Idempotency-Key", UUID.randomUUID().toString())
                        .with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
    }

    @Test
    void multipleAuthorizedPeopleReceiveIndependentDeliveriesAndOnlyTheyCanReadLocation() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account first = createPerson("Confianza Uno");
        Account second = createPerson("Confianza Dos");
        owner.getPersonProfile().updateLocationPreference(true,
                new LocationCoordinates(new java.math.BigDecimal("-38.123456"),
                        new java.math.BigDecimal("-72.123456")));
        accountRepository.saveAndFlush(owner);
        UUID firstRelationship = addTrust(owner, first);
        addTrust(owner, second);
        trustService.updatePermissions(owner.getEmailNormalized(), firstRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        UUID secondRelationship = relationshipRepository.findByOwner_IdAndTrustedPerson_Id(owner.getId(), second.getId())
                .orElseThrow().getId();
        trustService.updatePermissions(owner.getEmailNormalized(), secondRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));

        MvcResult created = activation(owner, UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasTrustedRecipients").value(true))
                .andExpect(jsonPath("$.alert.state").value("SENT"))
                .andExpect(jsonPath("$.alert.approximateLocation").doesNotExist())
                .andReturn();
        UUID alertId = alertId(created);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId)).hasSize(2)
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.SENT)
                .hasSize(1);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.PENDING)
                .hasSize(1);
        assertThat(mailSender.count()).isEqualTo(1);

        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(first.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.approximateLocation.latitude").value(-38.1235))
                .andExpect(jsonPath("$.approximateLocation.longitude").value(-72.1235));
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(createPerson("No autorizada").getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(createPerson("No autorizada dos").getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(mailSender.bodies()).allSatisfy(body -> {
            assertThat(body).doesNotContain("-38.1235", "-72.1235", owner.getEmailNormalized());
            assertThat(body).contains("/login");
        });
    }

    @Test
    void disabledLocationIsNotPersistedOrReturnedToAnAuthorizedRecipient() throws Exception {
        Account owner = createPerson("Titular sin ubicación compartida");
        Account trusted = createPerson("Confianza");
        owner.getPersonProfile().updateLocationPreference(false,
                new LocationCoordinates(new java.math.BigDecimal("-38.1234"),
                        new java.math.BigDecimal("-72.1234")));
        accountRepository.saveAndFlush(owner);
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));

        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());

        var alert = alertRepository.findById(alertId).orElseThrow();
        assertThat(alert.getApproximateLatitude()).isNull();
        assertThat(alert.getApproximateLongitude()).isNull();
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(trusted.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approximateLocation").doesNotExist());
    }

    @Test
    void revokingPermissionAfterDeliveryPreventsFurtherStatusAndResponseAccess() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());

        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId, Set.of());

        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(trusted.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(owner.getEmailNormalized()))));
        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void revokingAndRegrantingPermissionDoesNotReactivateTheOldDelivery() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId, Set.of());
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(alertRepository.findById(alertId).orElseThrow().getState())
                .isEqualTo(EmergencyAlertStatus.NO_RESPONSE);
        assertThat(alertRepository.findById(alertId).orElseThrow().getResponseAt()).isNull();
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.CANCELLED);
    }

    @Test
    void failedDeliveryCannotAnswerEvenWhileRelationshipPermissionIsCurrent() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        var delivery = deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst();
        jdbcTemplate.update("""
                update emergency_alert_delivery set status='FAILED', attempt_count=8,
                    lease_until=null, lease_token=null, last_error_code='RETRY_LIMIT_REACHED' where id=?
                """, delivery.getId());

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());
        var alert = alertRepository.findById(alertId).orElseThrow();
        assertThat(alert.getState()).isEqualTo(EmergencyAlertStatus.CREATED);
        assertThat(alert.getResponseAt()).isNull();
        clock.setInstant(BASE.plusSeconds(600));
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(trusted.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isNotFound());
        assertThat(alertRepository.findById(alertId).orElseThrow().getState())
                .isEqualTo(EmergencyAlertStatus.CREATED);
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("NO_RESPONSE"))
                .andExpect(jsonPath("$.callActionsAvailable").value(true));
    }

    @Test
    void locationIsDeletedAtInclusiveDeadlineAndLateAuthorizedResponseCannotRestoreIt() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        owner.getPersonProfile().updateLocationPreference(true,
                new LocationCoordinates(new java.math.BigDecimal("-38.123456"),
                        new java.math.BigDecimal("-72.123456")));
        accountRepository.saveAndFlush(owner);
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());

        clock.setInstant(BASE.plusSeconds(599));
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(trusted.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("SENT"))
                .andExpect(jsonPath("$.callActionsAvailable").value(false))
                .andExpect(jsonPath("$.approximateLocation.latitude").value(-38.1235))
                .andExpect(jsonPath("$.approximateLocation.longitude").value(-72.1235));

        clock.setInstant(BASE.plusSeconds(600));
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(trusted.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("NO_RESPONSE"))
                .andExpect(jsonPath("$.callActionsAvailable").value(true))
                .andExpect(jsonPath("$.callActions[0].href").value("tel:131"))
                .andExpect(jsonPath("$.callActions[1].href").value("tel:132"))
                .andExpect(jsonPath("$.callActions[2].href").value("tel:133"))
                .andExpect(jsonPath("$.approximateLocation").doesNotExist());
        var expired = alertRepository.findById(alertId).orElseThrow();
        assertThat(expired.getApproximateLatitude()).isNull();
        assertThat(expired.getApproximateLongitude()).isNull();

        clock.setInstant(BASE.plusSeconds(601));
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(trusted.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("NO_RESPONSE"))
                .andExpect(jsonPath("$.approximateLocation").doesNotExist());

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"))
                .andExpect(jsonPath("$.callActionsAvailable").value(false))
                .andExpect(jsonPath("$.callActions").isEmpty())
                .andExpect(jsonPath("$.approximateLocation").doesNotExist());
    }

    @Test
    void deadlinePreventsNewAttemptsForPendingDeliveries() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        var delivery = deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst();
        assertThat(delivery.getStatus()).isEqualTo(EmergencyAlertDeliveryStatus.PENDING);
        jdbcTemplate.update("update emergency_alert_delivery set available_at=? where id=?", now(), delivery.getId());
        int attemptsBeforeDeadline = mailSender.count();

        clock.setInstant(BASE.plusSeconds(600));
        dispatcher.dispatchDueBatch();

        assertThat(alertRepository.findById(alertId).orElseThrow().getState())
                .isEqualTo(EmergencyAlertStatus.NO_RESPONSE);
        assertThat(deliveryRepository.findById(delivery.getId()).orElseThrow().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.CANCELLED);
        assertThat(mailSender.count()).isEqualTo(attemptsBeforeDeadline);
    }

    @Test
    void deliveryClaimedBeforeDeadlineMayFinishButPendingRecipientIsNotClaimedAfterDeadline() throws Exception {
        Account owner = createPerson("Titular SOS con envío en curso");
        owner.getPersonProfile().updateLocationPreference(true,
                new LocationCoordinates(new java.math.BigDecimal("-38.1234"),
                        new java.math.BigDecimal("-72.1234")));
        accountRepository.saveAndFlush(owner);
        Account first = createPerson("Primera confianza");
        Account second = createPerson("Segunda confianza");
        UUID firstRelationship = addTrust(owner, first);
        UUID secondRelationship = addTrust(owner, second);
        trustService.updatePermissions(owner.getEmailNormalized(), firstRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        trustService.updatePermissions(owner.getEmailNormalized(), secondRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setAfterSend(() -> clock.setInstant(BASE.plusSeconds(600)));

        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andReturn());

        assertThat(alertRepository.findById(alertId).orElseThrow().getState())
                .isEqualTo(EmergencyAlertStatus.NO_RESPONSE);
        assertThat(alertRepository.findById(alertId).orElseThrow().getApproximateLatitude()).isNull();
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.SENT)
                .hasSize(1);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.PENDING)
                .hasSize(1);
        int attemptsAtDeadline = mailSender.count();

        dispatcher.dispatchDueBatch();

        assertThat(mailSender.count()).isEqualTo(attemptsAtDeadline);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .allSatisfy(delivery -> assertThat(delivery.getStatus())
                        .isIn(EmergencyAlertDeliveryStatus.SENT, EmergencyAlertDeliveryStatus.CANCELLED));
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.CANCELLED)
                .hasSize(1);
    }

    @Test
    void authorizedResponseBeforeDeadlineStopsEscalation() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        clock.setInstant(BASE.plusSeconds(599));

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"))
                .andExpect(jsonPath("$.callActionsAvailable").value(false));
        clock.setInstant(BASE.plusSeconds(601));
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"))
                .andExpect(jsonPath("$.callActionsAvailable").value(false));
    }

    @Test
    void respondingContactCanRepeatAfterItsDeliveryIsCancelledByAlertClosure() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"));
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.CANCELLED);

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"))
                .andExpect(jsonPath("$.callActionsAvailable").value(false));
    }

    @Test
    void anotherRecipientCannotReplaceTheContactWhoAlreadyResponded() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account first = createPerson("Confianza Uno");
        Account second = createPerson("Confianza Dos");
        UUID firstRelationship = addTrust(owner, first);
        UUID secondRelationship = addTrust(owner, second);
        trustService.updatePermissions(owner.getEmailNormalized(), firstRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        trustService.updatePermissions(owner.getEmailNormalized(), secondRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"));
        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(second.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());

        var alert = alertRepository.findById(alertId).orElseThrow();
        assertThat(alert.getResponder().getId()).isEqualTo(first.getId());
        assertThat(alert.getResponseAt()).isEqualTo(now());
    }

    @Test
    void revocationBeforeDispatchCancelsPendingNoticeAndMakesCallsAvailable() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);

        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.PENDING);

        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId, Set.of());

        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.CANCELLED);
        mockMvc.perform(get(ROUTE + "/" + alertId).with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("NO_RESPONSE"))
                .andExpect(jsonPath("$.callActionsAvailable").value(true));
    }

    @Test
    void activationIsIdempotentCsrfProtectedAndRepeatedResponseIsStable() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        String key = UUID.randomUUID().toString();

        activation(owner, key).andExpect(status().isCreated());
        MvcResult duplicate = activation(owner, key).andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false)).andReturn();
        UUID alertId = alertId(duplicate);
        assertThat(alertRepository.countByOwner_Id(owner.getId())).isEqualTo(1);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId)).hasSize(1);
        assertThat(mailSender.count()).isEqualTo(1);

        mockMvc.perform(post(ROUTE).header("Idempotency-Key", UUID.randomUUID().toString())
                        .with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ROUTE).header("Idempotency-Key", UUID.randomUUID().toString()).with(csrf()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ROUTE + "/" + alertId + "/cancel")
                        .with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk());
        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(trusted.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"));
        mockMvc.perform(post(ROUTE + "/" + alertId + "/cancel")
                        .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"));
    }

    @Test
    void ownerCancellationIsIdempotentAndHidesCallActions() throws Exception {
        Account owner = createPerson("Titular SOS");
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        mockMvc.perform(post(ROUTE + "/" + alertId + "/cancel")
                        .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CANCELLED"))
                .andExpect(jsonPath("$.callActionsAvailable").value(false));
        mockMvc.perform(post(ROUTE + "/" + alertId + "/cancel")
                        .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CANCELLED"));
        mockMvc.perform(post(ROUTE + "/" + alertId + "/cancel")
                        .with(user(createPerson("Otra persona").getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancellingWhileDeliveryIsPendingPreventsLaterDispatch() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        var delivery = deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst();
        assertThat(delivery.getStatus()).isEqualTo(EmergencyAlertDeliveryStatus.PENDING);

        mockMvc.perform(post(ROUTE + "/" + alertId + "/cancel")
                        .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CANCELLED"));
        int attemptsBeforeJob = mailSender.count();
        clock.setInstant(BASE.plusSeconds(900));
        dispatcher.dispatchDueBatch();

        assertThat(deliveryRepository.findById(delivery.getId()).orElseThrow().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.CANCELLED);
        assertThat(mailSender.count()).isEqualTo(attemptsBeforeJob);
    }

    @Test
    void responseAfterClaimClosesOtherPendingDeliveriesButDoesNotRevokeStartedSmtpAttempt() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account first = createPerson("Confianza Uno");
        Account second = createPerson("Confianza Dos");
        UUID firstRelationship = addTrust(owner, first);
        UUID secondRelationship = addTrust(owner, second);
        trustService.updatePermissions(owner.getEmailNormalized(), firstRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        trustService.updatePermissions(owner.getEmailNormalized(), secondRelationship,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        var firstDelivery = deliveryRepository.findByAlert_IdAndRecipient_Id(alertId, first.getId()).orElseThrow();
        var secondDelivery = deliveryRepository.findByAlert_IdAndRecipient_Id(alertId, second.getId()).orElseThrow();
        jdbcTemplate.update("update emergency_alert_delivery set available_at=? where id=?",
                now(), firstDelivery.getId());

        var claim = deliveryTransactions.claimOne(firstDelivery.getId(), now()).orElseThrow();
        mockMvc.perform(post(ROUTE + "/" + alertId + "/response")
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESPONDED"))
                .andExpect(jsonPath("$.callActionsAvailable").value(false));

        mailSender.setFail(false);
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(claim.recipientEmail());
        message.setText("mensaje de prueba");
        mailSender.send(message);
        deliveryTransactions.markSent(claim.id(), claim.leaseToken(), now());

        assertThat(alertRepository.findById(alertId).orElseThrow().getState())
                .isEqualTo(EmergencyAlertStatus.RESPONDED);
        assertThat(deliveryRepository.findById(firstDelivery.getId()).orElseThrow().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.SENT);
        assertThat(deliveryRepository.findById(secondDelivery.getId()).orElseThrow().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.CANCELLED);
    }

    @Test
    void cancellationAfterClaimDoesNotResurrectTheAlertWhenSmtpAttemptFinishes() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        var delivery = deliveryRepository.findByAlert_IdAndRecipient_Id(alertId, trusted.getId()).orElseThrow();
        jdbcTemplate.update("update emergency_alert_delivery set available_at=? where id=?",
                now(), delivery.getId());
        var claim = deliveryTransactions.claimOne(delivery.getId(), now()).orElseThrow();

        mockMvc.perform(post(ROUTE + "/" + alertId + "/cancel")
                        .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CANCELLED"));
        mailSender.setFail(false);
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(claim.recipientEmail());
        message.setText("mensaje de prueba");
        mailSender.send(message);
        deliveryTransactions.markSent(claim.id(), claim.leaseToken(), now());

        assertThat(alertRepository.findById(alertId).orElseThrow().getState())
                .isEqualTo(EmergencyAlertStatus.CANCELLED);
        assertThat(deliveryRepository.findById(delivery.getId()).orElseThrow().getStatus())
                .isEqualTo(EmergencyAlertDeliveryStatus.SENT);
    }

    @Test
    void expiredSendingLeaseCanBeReclaimedAndRetriesAreDurable() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        var delivery = deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst();
        UUID leaseToken = UUID.randomUUID();
        jdbcTemplate.update("""
                update emergency_alert_delivery set status='SENDING', lease_token=?,
                    lease_until=?, available_at=?, attempt_count=1 where id=?
                """, leaseToken, OffsetDateTime.ofInstant(BASE.plusSeconds(300), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(BASE.minus(Duration.ofHours(1)), ZoneOffset.UTC), delivery.getId());

        clock.setInstant(BASE.plusSeconds(301));
        mailSender.setFail(true);
        dispatcher.dispatchDueBatch();

        var reclaimed = deliveryRepository.findById(delivery.getId()).orElseThrow();
        assertThat(reclaimed.getAttemptCount()).isEqualTo(2);
        assertThat(reclaimed.getStatus()).isEqualTo(EmergencyAlertDeliveryStatus.PENDING);
        assertThat(reclaimed.getAvailableAt()).isAfter(OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }

    @Test
    void twoWorkersCannotClaimOneDeliveryAtTheSameTime() throws Exception {
        Account owner = createPerson("Titular SOS");
        Account trusted = createPerson("Confianza");
        UUID relationshipId = addTrust(owner, trusted);
        trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        var delivery = deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId).getFirst();
        jdbcTemplate.update("update emergency_alert_delivery set available_at=? where id=?", now(), delivery.getId());

        var first = java.util.concurrent.CompletableFuture.supplyAsync(() -> deliveryTransactions.claimOne(delivery.getId(), now()));
        var second = java.util.concurrent.CompletableFuture.supplyAsync(() -> deliveryTransactions.claimOne(delivery.getId(), now()));
        var results = List.of(first.get(), second.get());
        assertThat(results.stream().filter(java.util.Optional::isPresent).count()).isEqualTo(1);
    }

    @Test
    void activationIsBoundedAndScheduledDispatchResumesPersistedDeliveriesAfterAnIsolatedSmtpFailure()
            throws Exception {
        Account owner = createPerson("Titular SOS");
        for (int index = 0; index < 10; index++) {
            Account trusted = createPerson("Confianza " + index);
            UUID relationshipId = addTrust(owner, trusted);
            trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                    Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        }
        mailSender.setDelayMillis(120);
        long startedNanos = System.nanoTime();
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        Duration activationDuration = Duration.ofNanos(System.nanoTime() - startedNanos);

        List<cl.entrenos.emergency.domain.EmergencyAlertDelivery> deliveries =
                deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId);
        assertThat(deliveries).hasSize(10);
        assertThat(activationDuration).isLessThan(Duration.ofSeconds(3));
        assertThat(mailSender.count()).isEqualTo(1);
        assertThat(deliveries).filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.SENT)
                .hasSize(1);
        assertThat(deliveries).filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.PENDING)
                .hasSize(9);

        mailSender.setDelayMillis(0);
        var dueIds = deliveryRepository.findDueIds(now(),
                org.springframework.data.domain.PageRequest.of(0, 10));
        mailSender.failNextSend();
        var firstScheduledBatch = dispatcher.dispatchDueBatch(2);
        assertThat(firstScheduledBatch.claimed()).isEqualTo(2);
        assertThat(firstScheduledBatch.failed()).isEqualTo(1);
        assertThat(firstScheduledBatch.sent()).isEqualTo(1);

        var secondScheduledBatch = dispatcher.dispatchDueBatch(10);
        assertThat(secondScheduledBatch.claimed()).isEqualTo(2);
        assertThat(secondScheduledBatch.sent()).isEqualTo(2);
        var thirdScheduledBatch = dispatcher.dispatchDueBatch();
        assertThat(thirdScheduledBatch.claimed()).isEqualTo(2);
        assertThat(thirdScheduledBatch.sent()).isEqualTo(2);
        var fourthScheduledBatch = dispatcher.dispatchDueBatch();
        assertThat(fourthScheduledBatch.claimed()).isEqualTo(2);
        assertThat(fourthScheduledBatch.sent()).isEqualTo(2);
        var fifthScheduledBatch = dispatcher.dispatchDueBatch();
        assertThat(fifthScheduledBatch.claimed()).isEqualTo(1);
        assertThat(fifthScheduledBatch.sent()).isEqualTo(1);
        var remainingFailed = deliveryRepository.findById(dueIds.getFirst()).orElseThrow();
        assertThat(remainingFailed.getStatus()).isEqualTo(EmergencyAlertDeliveryStatus.PENDING);
        assertThat(remainingFailed.getAttemptCount()).isEqualTo(1);

        clock.setInstant(BASE.plusSeconds(60));
        var retry = dispatcher.dispatchDueBatch(2);
        assertThat(retry.claimed()).isEqualTo(1);
        assertThat(retry.sent()).isEqualTo(1);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .allSatisfy(delivery -> assertThat(delivery.getStatus())
                        .isEqualTo(EmergencyAlertDeliveryStatus.SENT));
        assertThat(mailSender.count()).isEqualTo(11);
    }

    @Test
    void runtimeBudgetStopsBeforeClaimingAnotherDeliveryAndLeavesItRecoverable() throws Exception {
        Account owner = createPerson("Titular SOS con presupuesto");
        List<Account> recipients = List.of(
                createPerson("Confianza presupuesto uno"),
                createPerson("Confianza presupuesto dos"),
                createPerson("Confianza presupuesto tres"));
        for (Account recipient : recipients) {
            UUID relationshipId = addTrust(owner, recipient);
            trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                    Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        }
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        assertThat(mailSender.count()).isEqualTo(1);
        clock.setInstant(BASE.plusSeconds(60));
        mailSender.setFail(false);
        java.util.concurrent.atomic.AtomicLong ticker = new java.util.concurrent.atomic.AtomicLong();
        mailSender.setAfterSend(() -> ticker.addAndGet(Duration.ofSeconds(25).toNanos()));

        var result = dispatcher.dispatchDueBatch(3,
                DispatchBudget.forDuration(Duration.ofSeconds(50), ticker::get));

        assertThat(result.claimed()).isEqualTo(1);
        assertThat(result.sent()).isEqualTo(1);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.PENDING)
                .hasSize(2);

        mailSender.setAfterSend(null);
        var recovery = dispatcher.dispatchDueBatch(3);
        assertThat(recovery.claimed()).isEqualTo(2);
        assertThat(recovery.sent()).isEqualTo(2);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .allSatisfy(delivery -> assertThat(delivery.getStatus())
                        .isEqualTo(EmergencyAlertDeliveryStatus.SENT));
    }

    @Test
    void emergencyDefaultBatchIsIndependentFromActivityCancellationBatch() throws Exception {
        Account owner = createPerson("Titular lote SOS separado");
        for (int index = 0; index < 3; index++) {
            Account recipient = createPerson("Contacto lote SOS " + index);
            UUID relationshipId = addTrust(owner, recipient);
            trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                    Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        }
        mailSender.setFail(true);
        UUID alertId = alertId(activation(owner, UUID.randomUUID().toString()).andReturn());
        clock.setInstant(BASE.plusSeconds(60));
        mailSender.setFail(false);

        var result = dispatcher.dispatchDueBatch();

        assertThat(result.claimed()).isEqualTo(2);
        assertThat(result.sent()).isEqualTo(2);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.SENT)
                .hasSize(2);
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .filteredOn(delivery -> delivery.getStatus() == EmergencyAlertDeliveryStatus.PENDING)
                .hasSize(1);
    }

    @Test
    void persistentWorkerDrainsEveryAuthorizedDeliveryBeyondOneBatchAndRepeatedWorkIsIdempotent()
            throws Exception {
        Account owner = createPerson("Titular fanout durable");
        for (int index = 0; index < 7; index++) {
            Account recipient = createPerson("Contacto fanout durable " + index);
            UUID relationshipId = addTrust(owner, recipient);
            trustService.updatePermissions(owner.getEmailNormalized(), relationshipId,
                    Set.of(TrustPermissionCategory.EMERGENCY_ALERTS));
        }
        String key = UUID.randomUUID().toString();

        MvcResult created = activation(owner, key).andExpect(status().isCreated()).andReturn();
        UUID alertId = alertId(created);
        List<cl.entrenos.emergency.domain.EmergencyAlertDelivery> persisted =
                deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId);
        assertThat(persisted).hasSize(7);
        assertThat(persisted).filteredOn(row -> row.getStatus() == EmergencyAlertDeliveryStatus.PENDING)
                .hasSize(6);
        assertThat(mailSender.count()).isEqualTo(1);

        var firstWorker = java.util.concurrent.CompletableFuture.supplyAsync(batchProcessor::dispatchUntilIdle);
        var duplicateWorker = java.util.concurrent.CompletableFuture.supplyAsync(batchProcessor::dispatchUntilIdle);
        var drained = List.of(firstWorker.get(), duplicateWorker.get());
        assertThat(drained.stream().mapToInt(EmergencyAlertDeliveryBatchProcessor.DrainResult::claimed).sum())
                .isEqualTo(6);
        assertThat(drained.stream().mapToInt(EmergencyAlertDeliveryBatchProcessor.DrainResult::sent).sum())
                .isEqualTo(6);
        assertThat(drained.stream().mapToInt(EmergencyAlertDeliveryBatchProcessor.DrainResult::failed).sum())
                .isZero();
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId))
                .allSatisfy(row -> assertThat(row.getStatus()).isEqualTo(EmergencyAlertDeliveryStatus.SENT));
        assertThat(clock.instant()).isBefore(Instant.parse("2027-01-02T12:10:00Z"));

        var duplicateWork = batchProcessor.dispatchUntilIdle();
        assertThat(duplicateWork.claimed()).isZero();
        activation(owner, key).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false));
        assertThat(deliveryRepository.findAllByAlert_IdOrderByIdAsc(alertId)).hasSize(7);
        assertThat(mailSender.count()).isEqualTo(7);
    }

    private org.springframework.test.web.servlet.ResultActions activation(Account owner, String key) throws Exception {
        return mockMvc.perform(post(ROUTE).header("Idempotency-Key", key)
                .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON));
    }

    private UUID alertId(MvcResult result) throws Exception {
        return UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(result.getResponse().getContentAsString()).path("alert").path("id").asText());
    }

    private Account createPerson(String label) {
        String email = "rf24-" + UUID.randomUUID() + "@example.cl";
        Account person = Account.pendingPerson(email, passwordEncoder.encode("PruebaSegura2026!"), now());
        person.attachPersonProfile(new PersonProfile(label, 1980, null, "Temuco", Set.of(), TextSize.STANDARD, null));
        person.applyAdminDecision(ReviewDecision.APPROVE, now());
        person.markEmailVerified(now());
        return accountRepository.saveAndFlush(person);
    }

    private UUID addTrust(Account owner, Account recipient) {
        String hash = TokenHasher.sha256(UUID.randomUUID().toString());
        TrustInvitation invitation = new TrustInvitation(owner, recipient.getEmailNormalized(),
                "Confianza", "Familiar", hash, now());
        invitation.accept(recipient, now());
        invitationRepository.saveAndFlush(invitation);
        TrustRelationship relationship = new TrustRelationship(invitation, recipient, now());
        return relationshipRepository.saveAndFlush(relationship).getId();
    }

    private void addPendingInvitation(Account owner, Account recipient) {
        TrustInvitation invitation = new TrustInvitation(owner, recipient.getEmailNormalized(), "Confianza",
                "Familiar", TokenHasher.sha256(UUID.randomUUID().toString()), now());
        invitationRepository.saveAndFlush(invitation);
    }

    private Account createPendingPerson() {
        Account person = Account.pendingPerson("rf24-pending-" + UUID.randomUUID() + "@example.cl",
                passwordEncoder.encode("PruebaSegura2026!"), now());
        person.attachPersonProfile(new PersonProfile("Pendiente", 1980, null, null, Set.of(), TextSize.STANDARD, null));
        return accountRepository.saveAndFlush(person);
    }

    private Account createOrganization() {
        Account account = Account.pendingOrganization("rf24-org-" + UUID.randomUUID() + "@example.cl",
                passwordEncoder.encode("PruebaSegura2026!"), now());
        account.applyOrganizationDecision(ReviewDecision.APPROVE);
        return accountRepository.saveAndFlush(account);
    }

    private Account createAdmin() {
        return accountRepository.saveAndFlush(Account.initialAdmin(
                "rf24-admin-" + UUID.randomUUID() + "@example.cl",
                passwordEncoder.encode("PruebaSegura2026!"), now()));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    @TestConfiguration
    static class ClockConfiguration {
        @Bean @Primary MutableClock emergencyTestClock() { return new MutableClock(); }
        @Bean @Primary TestMailSender emergencyTestMailSender() { return new TestMailSender(); }
    }

    static final class TestMailSender extends JavaMailSenderImpl {
        private final java.util.concurrent.atomic.AtomicInteger sends = new java.util.concurrent.atomic.AtomicInteger();
        private volatile boolean fail;
        private volatile String failRecipient;
        private volatile long delayMillis;
        private volatile Runnable afterSend;
        private final java.util.concurrent.atomic.AtomicInteger failuresRemaining =
                new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.CopyOnWriteArrayList<String> bodies = new java.util.concurrent.CopyOnWriteArrayList<>();
        @Override public void send(SimpleMailMessage message) {
            sends.incrementAndGet();
            bodies.add(message.getText());
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new MailSendException("El remitente SMTP de prueba fue interrumpido.", exception);
                }
            }
            Runnable callback = afterSend;
            if (callback != null) {
                callback.run();
            }
            boolean selectedRecipientFailed = failRecipient != null
                    && java.util.Arrays.asList(message.getTo()).contains(failRecipient);
            boolean failNext = failuresRemaining.getAndUpdate(value -> Math.max(0, value - 1)) > 0;
            if (fail || selectedRecipientFailed || failNext) {
                throw new MailSendException("Fallo SMTP de prueba.");
            }
        }
        void setFail(boolean value) { fail = value; }
        void setFailRecipient(String recipient) { failRecipient = recipient; }
        void failNextSend() { failuresRemaining.set(1); }
        void setDelayMillis(long value) { delayMillis = value; }
        void setAfterSend(Runnable value) { afterSend = value; }
        int count() { return sends.get(); }
        List<String> bodies() { return List.copyOf(bodies); }
        void reset() {
            fail = false;
            failRecipient = null;
            delayMillis = 0;
            afterSend = null;
            failuresRemaining.set(0);
            sends.set(0);
            bodies.clear();
        }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> instant = new AtomicReference<>(BASE);
        void setInstant(Instant value) { instant.set(value); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant.get(); }
    }
}
