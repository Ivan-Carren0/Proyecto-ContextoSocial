package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCancellationNotice;
import cl.entrenos.activity.domain.ActivityCancellationNoticeStatus;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationPost;
import cl.entrenos.activity.domain.OrganizationPostCategory;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityCancellationNoticeRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationPostRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.ActivityManagementService;
import cl.entrenos.activity.service.ActivityManagementView;
import cl.entrenos.activity.service.ActivityEnrollmentService;
import cl.entrenos.activity.service.CreatorActivityCancellationEmailSender;
import cl.entrenos.activity.service.CreateActivityCommand;
import cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityFullException;
import cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityNotPublishedException;
import cl.entrenos.activity.service.ActivityManagementExceptions.CapacityBelowConfirmedException;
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
import org.springframework.mail.SimpleMailMessage;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mail.MailSendException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ActivityManagementTest.ManagementClockConfiguration.class)
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:rf16-management-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class ActivityManagementTest {
    private static final Instant BASE = Instant.parse("2026-07-01T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private AccountRepository accountRepository;
    @Autowired private OrganizationProfileRepository organizationProfileRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private ActivityEnrollmentRepository enrollmentRepository;
    @Autowired private ActivityCancellationNoticeRepository noticeRepository;
    @Autowired private OrganizationPostRepository organizationPostRepository;
    @Autowired private ActivityManagementService managementService;
    @Autowired private ActivityEnrollmentService enrollmentService;
    @Autowired private CreatorActivityCancellationEmailSender cancellationEmailSender;
    @Autowired private MutableClock clock;

    @MockitoBean private org.springframework.mail.javamail.JavaMailSender mailSender;

    @BeforeEach
    void clean() {
        noticeRepository.deleteAll();
        enrollmentRepository.deleteAll();
        organizationPostRepository.deleteAll();
        activityRepository.deleteAll();
        organizationProfileRepository.deleteAll();
        accountRepository.deleteAll();
        reset(mailSender);
        clock.setInstant(BASE);
    }

    @Test
    void creatorCanEditOwnActivityWithCreationValidationAndUpdatedFields() throws Exception {
        Account creator = savePerson("editora@ejemplo.cl", "Camila", "dato privado");
        Activity activity = saveActivity(creator, BASE.plusSeconds(48 * 3600L), 8, "Título anterior");

        mockMvc.perform(put("/api/mi/actividades/" + activity.getId())
                        .with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(validJson("Título actualizado", 8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Título actualizado"))
                .andExpect(jsonPath("$.category").value("Cultura y aprendizaje"))
                .andExpect(jsonPath("$.capacity").value(8));

        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getTitle, Activity::getCategory, Activity::getCapacity)
                .containsExactly("Título actualizado", "Cultura y aprendizaje", 8);
    }

    @Test
    void editRejectsForeignOwnerInvalidCategoryAndCapacityBelowConfirmedWithoutMutation() throws Exception {
        Account owner = savePerson("dueña@ejemplo.cl", "Dueña", null);
        Account stranger = savePerson("otra@ejemplo.cl", "Otra", null);
        Account participant = savePerson("participante@ejemplo.cl", "Participante", null);
        Account secondParticipant = savePerson("segunda-participante@ejemplo.cl", "Segunda", null);
        Activity activity = saveActivity(owner, BASE.plusSeconds(48 * 3600L), 2, "Original");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(participant, activity, now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(secondParticipant, activity, now()));

        mockMvc.perform(put("/api/mi/actividades/" + activity.getId())
                        .with(user(stranger.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(validJson("Ajena", 2)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/mi/actividades/" + activity.getId())
                        .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(validJson("Categoría inválida", 2)
                                .replace("Cultura y aprendizaje", "Inventada")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ACTIVITY_DATA"));
        mockMvc.perform(put("/api/mi/actividades/" + activity.getId())
                        .with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(validJson("Capacidad menor", 1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAPACITY_BELOW_CONFIRMED"));

        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getTitle, Activity::getCapacity)
                .containsExactly("Original", 2);
    }

    @Test
    void organizationCanManageOwnActivityAndReadRosterWithoutPrivateParticipantData() throws Exception {
        Account organization = saveOrganization("organizacion@ejemplo.cl");
        Account differentOrganization = saveOrganization("otra-organizacion@ejemplo.cl");
        Account participant = savePerson("inscrita@ejemplo.cl", "Nombre público", "necesidad privada");
        Activity activity = saveActivity(organization, BASE.plusSeconds(48 * 3600L), 3, "Actividad organización");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(participant, activity, now()));

        mockMvc.perform(get("/api/mi/actividades").with(user(organization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(activity.getId().toString()))
                .andExpect(jsonPath("$[0].confirmedParticipants").value(1));
        mockMvc.perform(get("/api/mi/actividades/" + activity.getId() + "/participantes")
                        .with(user(organization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].displayName").value("Nombre público"))
                .andExpect(jsonPath("$[0].status").value("CONFIRMED"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("inscrita@ejemplo.cl"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("necesidad privada"))));
        mockMvc.perform(put("/api/mi/actividades/" + activity.getId())
                        .with(user(organization.getEmailNormalized()).roles("ORGANIZATION")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(validJson("Actividad organización actualizada", 3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Actividad organización actualizada"));
        mockMvc.perform(post("/api/mi/actividades/" + activity.getId() + "/cancelacion")
                        .with(user(organization.getEmailNormalized()).roles("ORGANIZATION")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(get("/api/mi/actividades/" + activity.getId() + "/participantes")
                        .with(user(organization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("CANCELLED"));
        mockMvc.perform(get("/api/mi/actividades/" + activity.getId() + "/participantes")
                        .with(user(participant.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/mi/actividades/" + activity.getId() + "/participantes")
                        .with(user(differentOrganization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isNotFound());
    }

    @Test
    void administratorAndUnverifiedOrganizationCannotManageActivitiesAndWritesRequireCsrf() throws Exception {
        Account owner = savePerson("propietaria@ejemplo.cl", "Dueña", null);
        Account admin = accountRepository.saveAndFlush(Account.initialAdmin("admin@ejemplo.cl", "hash", now()));
        Account pendingOrganization = saveOrganization("pendiente-org@ejemplo.cl", OrganizationVerificationState.PENDING);
        Activity activity = saveActivity(owner, BASE.plusSeconds(48 * 3600L), 4, "Privada");

        mockMvc.perform(get("/api/mi/actividades").with(user(admin.getEmailNormalized()).roles("ADMIN")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/mi/actividades").with(user(pendingOrganization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/mi/actividades/" + activity.getId() + "/cancelacion")
                        .with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getStatus).isEqualTo(ActivityStatus.PUBLISHED);
    }

    @Test
    void cancellationAtExactTwentyFourHourCutoffClosesEnrollmentsAndNotifiesAllConfirmedOnce() throws Exception {
        Account creator = savePerson("creadora@ejemplo.cl", "Creadora", null);
        Account first = savePerson("primera@ejemplo.cl", "Primera", null);
        Account second = savePerson("segunda@ejemplo.cl", "Segunda", null);
        Account alreadyCancelled = savePerson("ya-cancelada@ejemplo.cl", "Cancelada antes", null);
        Activity activity = saveActivity(creator, BASE.plusSeconds(24 * 3600L), 2, "Taller comunitario");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(first, activity, now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(second, activity, now()));
        ActivityEnrollment oldCancellation = new ActivityEnrollment(alreadyCancelled, activity, now());
        oldCancellation.markCancelled(now());
        enrollmentRepository.saveAndFlush(oldCancellation);

        mockMvc.perform(post("/api/mi/actividades/" + activity.getId() + "/cancelacion")
                        .with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.confirmedParticipants").value(0))
                .andExpect(jsonPath("$.availableSlots").value(2));

        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(first.getId(), activity.getId()))
                .get().extracting(e -> e.getStatus()).isEqualTo(ActivityEnrollmentStatus.CANCELLED);
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(second.getId(), activity.getId()))
                .get().extracting(e -> e.getStatus()).isEqualTo(ActivityEnrollmentStatus.CANCELLED);
        verify(mailSender, times(2)).send(org.mockito.ArgumentMatchers.any(SimpleMailMessage.class));
        assertThat(noticeRepository.findByActivityIdOrderByPersonAccountId(activity.getId()))
                .hasSize(2)
                .allSatisfy(notice -> {
                    assertThat(notice.getStatus()).isEqualTo(ActivityCancellationNoticeStatus.SENT);
                    assertThat(notice.getAttemptCount()).isEqualTo(1);
                    assertThat(notice.getSentAt()).isNotNull();
                });

        mockMvc.perform(post("/api/mi/actividades/" + activity.getId() + "/cancelacion")
                        .with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(mailSender, times(2)).send(org.mockito.ArgumentMatchers.any(SimpleMailMessage.class));
        mockMvc.perform(get("/api/mi/inscripciones").with(user(first.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[0].occupiedSlots").value(0))
                .andExpect(jsonPath("$[0].availableSlots").value(2));
        assertThat(activityRepository.findByIdAndStatus(activity.getId(), ActivityStatus.PUBLISHED)).isEmpty();
        mockMvc.perform(post("/api/actividades/" + activity.getId() + "/inscripcion")
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void failedCancellationEmailRemainsDurableAndIsRetriedAfterBackoff() throws Exception {
        Account creator = savePerson("reintento-creadora@ejemplo.cl", "Creadora", null);
        Account participant = savePerson("reintento-persona@ejemplo.cl", "Participante", null);
        Activity activity = saveActivity(creator, BASE.plusSeconds(48 * 3600L), 2, "Actividad con reintento");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(participant, activity, now()));
        doThrow(new MailSendException("smtp temporalmente no disponible"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        mockMvc.perform(post("/api/mi/actividades/" + activity.getId() + "/cancelacion")
                        .with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        List<ActivityCancellationNotice> pending = noticeRepository.findByActivityIdOrderByPersonAccountId(activity.getId());
        assertThat(pending).hasSize(1);
        assertThat(pending.getFirst().getStatus()).isEqualTo(ActivityCancellationNoticeStatus.PENDING);
        assertThat(pending.getFirst().getAttemptCount()).isEqualTo(1);
        assertThat(pending.getFirst().getLastErrorCode()).isEqualTo("MAIL_SEND_FAILED");
        assertThat(pending.getFirst().getAvailableAt()).isEqualTo(now().plusMinutes(1));

        reset(mailSender);
        clock.setInstant(BASE.plusSeconds(2 * 60L));
        cancellationEmailSender.retryPendingAfterStartup();
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));

        List<ActivityCancellationNotice> sent = noticeRepository.findByActivityIdOrderByPersonAccountId(activity.getId());
        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().getStatus()).isEqualTo(ActivityCancellationNoticeStatus.SENT);
        assertThat(sent.getFirst().getAttemptCount()).isEqualTo(2);
        assertThat(sent.getFirst().getSentAt()).isEqualTo(now());
    }

    @Test
    void concurrentRegistrationAndCapacityReductionNeverExceedCapacity() throws Exception {
        Account creator = savePerson("concurrencia-creadora@ejemplo.cl", "Creadora", null);
        Account firstParticipant = savePerson("concurrencia-primera@ejemplo.cl", "Primera", null);
        Account racingParticipant = savePerson("concurrencia-segunda@ejemplo.cl", "Segunda", null);
        Activity activity = saveActivity(creator, BASE.plusSeconds(48 * 3600L), 2, "Cupos concurrentes");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(firstParticipant, activity, now()));

        List<Object> outcomes = runConcurrently(
                () -> managementService.updateOwnActivity(creator.getEmailNormalized(), activity.getId(),
                        command(LocalDate.of(2026, 7, 3), LocalTime.NOON, 60, 1)),
                () -> enrollmentService.register(racingParticipant.getEmailNormalized(), activity.getId()));

        assertThat(outcomes).hasSize(2);
        assertThat(outcomes).anyMatch(outcome -> outcome instanceof ActivityManagementView
                || outcome instanceof ActivityEnrollmentService.RegistrationResult);
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome instanceof ActivityManagementView
                || outcome instanceof ActivityEnrollmentService.RegistrationResult
                || outcome instanceof CapacityBelowConfirmedException
                || outcome instanceof ActivityFullException).isTrue());
        Activity finalActivity = activityRepository.findById(activity.getId()).orElseThrow();
        long confirmed = enrollmentRepository.countByActivity_IdAndStatus(activity.getId(), ActivityEnrollmentStatus.CONFIRMED);
        assertThat(confirmed).isLessThanOrEqualTo(finalActivity.getCapacity());
        assertThat(confirmed).isIn(1L, 2L);
    }

    @Test
    void concurrentRegistrationAndCancellationNeverConfirmsEnrollmentOnCancelledActivity() throws Exception {
        Account creator = savePerson("carrera-canceladora@ejemplo.cl", "Creadora", null);
        Account firstParticipant = savePerson("carrera-primera@ejemplo.cl", "Primera", null);
        Account racingParticipant = savePerson("carrera-segunda@ejemplo.cl", "Segunda", null);
        Activity activity = saveActivity(creator, BASE.plusSeconds(48 * 3600L), 3, "Cancelación concurrente");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(firstParticipant, activity, now()));

        List<Object> outcomes = runConcurrently(
                () -> managementService.cancelOwnActivity(creator.getEmailNormalized(), activity.getId()),
                () -> enrollmentService.register(racingParticipant.getEmailNormalized(), activity.getId()));

        assertThat(outcomes).anyMatch(ActivityManagementView.class::isInstance);
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome instanceof ActivityManagementView
                || outcome instanceof ActivityEnrollmentService.RegistrationResult
                || outcome instanceof ActivityNotPublishedException).isTrue());

        assertThat(activityRepository.findById(activity.getId()).orElseThrow().getStatus())
                .isEqualTo(ActivityStatus.CANCELLED);
        assertThat(enrollmentRepository.findAll()).allSatisfy(enrollment ->
                assertThat(enrollment.getStatus()).isEqualTo(ActivityEnrollmentStatus.CANCELLED));
        long cancelledEnrollmentCount = enrollmentRepository.findAll().stream()
                .filter(enrollment -> enrollment.getStatus() == ActivityEnrollmentStatus.CANCELLED).count();
        assertThat(noticeRepository.countByActivityId(activity.getId())).isEqualTo(cancelledEnrollmentCount);
        assertThat(enrollmentRepository.countByActivity_IdAndStatus(activity.getId(), ActivityEnrollmentStatus.CONFIRMED))
                .isZero();
    }

    private List<Object> runConcurrently(Callable<?> first, Callable<?> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Object> firstResult = executor.submit(() -> callAfterBarrier(first, ready, start));
            Future<Object> secondResult = executor.submit(() -> callAfterBarrier(second, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(firstResult.get(15, TimeUnit.SECONDS), secondResult.get(15, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static Object callAfterBarrier(Callable<?> action, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("No se liberó el inicio concurrente de la prueba.");
        }
        try {
            return action.call();
        } catch (RuntimeException expectedBusinessConflict) {
            return expectedBusinessConflict;
        }
    }

    @Test
    void cancellationOneSecondAfterTwentyFourHourCutoffIsRejected() throws Exception {
        Account creator = savePerson("tarde@ejemplo.cl", "Tarde", null);
        Activity activity = saveActivity(creator, BASE.plusSeconds(24 * 3600L), 2, "Cierre de plazo");
        clock.setInstant(BASE.plusSeconds(1));

        mockMvc.perform(post("/api/mi/actividades/" + activity.getId() + "/cancelacion")
                        .with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANCELLATION_CLOSED"));
        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getStatus).isEqualTo(ActivityStatus.PUBLISHED);
    }

    @Test
    void changingStartSynchronizesLinkedOrganizationPostExpirationInSameRequest() {
        Account organization = saveOrganization("org-post@ejemplo.cl");
        OrganizationProfile profile = organizationProfileRepository.findById(organization.getId()).orElseThrow();
        Activity activity = saveActivity(organization, BASE.plusSeconds(48 * 3600L), 10, "Actividad con novedad");
        OrganizationPost post = organizationPostRepository.saveAndFlush(new OrganizationPost(profile, activity,
                OrganizationPostCategory.ACTIVIDADES_SERVICIOS, "Novedad", "Descripción válida", "Temuco", now()));
        OffsetDateTime expirationBefore = post.getExpiresAt();
        CreateActivityCommand changed = command(LocalDate.of(2026, 7, 4), LocalTime.NOON, 60, 10);

        managementService.updateOwnActivity(organization.getEmailNormalized(), activity.getId(), changed);

        assertThat(organizationPostRepository.findById(post.getId())).get()
                .extracting(OrganizationPost::getExpiresAt)
                .isEqualTo(changedStartsAt().minusHours(2));
        assertThat(organizationPostRepository.findById(post.getId()).orElseThrow().getExpiresAt())
                .isAfter(expirationBefore);
    }

    private Account savePerson(String email, String displayName, String supportNeeds) {
        Account account = Account.pendingPerson(email, "hash", now());
        account.applyAdminDecision(ReviewDecision.APPROVE, now());
        account.markEmailVerified(now());
        account.attachPersonProfile(new PersonProfile(displayName, 1990, null, null, Set.of(), TextSize.STANDARD, supportNeeds));
        return accountRepository.saveAndFlush(account);
    }

    private Account saveOrganization(String email) {
        return saveOrganization(email, OrganizationVerificationState.VERIFIED);
    }

    private Account saveOrganization(String email, OrganizationVerificationState verificationState) {
        Account account = Account.pendingOrganization(email, "hash", now());
        account.applyOrganizationDecision(ReviewDecision.APPROVE);
        accountRepository.saveAndFlush(account);
        organizationProfileRepository.saveAndFlush(new OrganizationProfile(account.getId(), "Organización de prueba",
                UUID.randomUUID().toString().substring(0, 8) + "-5", email, "Comunitaria", "Responsable privado", verificationState));
        return account;
    }

    private Activity saveActivity(Account creator, Instant startsAt, int capacity, String title) {
        return activityRepository.saveAndFlush(new Activity(creator, title, "Socialización", "Descripción inicial",
                OffsetDateTime.ofInstant(startsAt, ZoneOffset.UTC), 60, capacity, "Centro comunitario",
                Set.of("Acceso universal"), now(), "Temuco", null));
    }

    private String validJson(String title, int capacity) {
        return """
                {"title":"%s","category":"Cultura y aprendizaje","date":"2026-07-03","time":"12:00",
                 "location":"Centro comunitario","durationMinutes":60,"capacity":%d,
                 "description":"Descripción actualizada","accessibilityOptions":"Acceso universal",
                 "commune":"Temuco"}
                """.formatted(title, capacity);
    }

    private CreateActivityCommand command(LocalDate date, LocalTime time, int duration, int capacity) {
        return new CreateActivityCommand("Actividad con novedad", "Socialización", date, time,
                "Centro comunitario", duration, capacity, "Descripción", "Acceso universal", "Temuco", null, null);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private OffsetDateTime changedStartsAt() {
        return LocalDate.of(2026, 7, 4).atTime(LocalTime.NOON).atZone(ZoneId.of("America/Santiago"))
                .toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ManagementClockConfiguration {
        @Bean
        @Primary
        MutableClock activityManagementClock() {
            return new MutableClock(BASE);
        }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        private MutableClock(Instant instant) {
            this(new AtomicReference<>(instant), ZoneOffset.UTC);
        }

        private MutableClock(AtomicReference<Instant> current, ZoneId zone) {
            this.current = current;
            this.zone = zone;
        }

        void setInstant(Instant instant) { current.set(instant); }
        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return new MutableClock(current, zone); }
        @Override public Instant instant() { return current.get(); }
    }
}
