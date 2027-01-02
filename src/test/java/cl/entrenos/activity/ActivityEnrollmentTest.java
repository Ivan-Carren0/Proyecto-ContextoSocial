package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityFullException;
import cl.entrenos.activity.service.ActivityEnrollmentService;
import cl.entrenos.activity.service.OrganizationActivitiesCancelledEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ActivityEnrollmentTest.EnrollmentClockConfiguration.class)
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:rf14-enrollment-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class ActivityEnrollmentTest {

    private static final Instant BASE = Instant.parse("2026-07-01T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private AccountRepository accountRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private ActivityEnrollmentRepository enrollmentRepository;
    @Autowired private ActivityEnrollmentService enrollmentService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ApplicationEventPublisher eventPublisher;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MutableClock clock;

    @Autowired
    private cl.entrenos.account.service.NotificationPreferenceService rf21PreferenceService;

    @MockitoBean
    private org.springframework.mail.javamail.JavaMailSender mailSender;

    @BeforeEach
    void cleanAndSetClock() {
        enrollmentRepository.deleteAll();
        activityRepository.deleteAll();
        accountRepository.deleteAll();
        clock.setInstant(BASE);
    }

    @AfterEach
    void resetClock() {
        clock.setInstant(BASE);
    }

    @Test
    void flywayAppliesV1ThroughV21AndCreatesEnrollmentConstraintsAndIndexes() {
        List<String> versions = jdbcTemplate.queryForList("""
                select version from flyway_schema_history
                where success = true and version is not null order by installed_rank
                """, String.class);
        assertThat(versions).containsExactly(
                "1", "2", "3", "4", "5", "6", "7", "8",
                "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.table_constraints
                where lower(table_name) = 'activity_enrollment' and constraint_type = 'UNIQUE'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.table_constraints
                where lower(table_name) = 'activity_enrollment' and constraint_type = 'FOREIGN KEY'
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.columns
                where lower(table_name) = 'activity_enrollment' and lower(column_name) = 'reminder_viewed_at'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.indexes
                where lower(table_name) = 'activity_enrollment'
                  and lower(index_name) in (
                      'ix_activity_enrollment_activity_status',
                      'ix_activity_enrollment_person_status',
                      'ix_activity_enrollment_reminder')
                """, Integer.class)).isEqualTo(3);
    }

    @Test
    void eligiblePersonCanRegisterIdempotentlyAndGetsCapacitySummary() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl");
        Activity activity = saveActivity(person, BASE.plus(Duration.ofDays(1)), 1, "Caminata comunitaria");

        mockMvc.perform(post(registrationUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.activity.title").value("Caminata comunitaria"))
                .andExpect(jsonPath("$.activity.capacity").value(1))
                .andExpect(jsonPath("$.occupiedSlots").value(1))
                .andExpect(jsonPath("$.availableSlots").value(0))
                .andExpect(jsonPath("$.needsSoonIndicator").value(false))
                .andExpect(jsonPath("$.reminderUnread").value(false));

        mockMvc.perform(post(registrationUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.occupiedSlots").value(1));

        assertThat(enrollmentRepository.countByActivity_IdAndStatus(activity.getId(), ActivityEnrollmentStatus.CONFIRMED))
                .isEqualTo(1);
        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getCapacity, Activity::getStatus)
                .containsExactly(1, ActivityStatus.PUBLISHED);
    }

    @Test
    void apiRequiresSessionAndEligiblePersonalAccountAndReturnsJsonErrors() throws Exception {
        Account person = saveActivePerson("elegible@ejemplo.cl");
        Account organization = saveActiveOrganization("org@ejemplo.cl");
        Account admin = accountRepository.saveAndFlush(
                Account.initialAdmin("admin@ejemplo.cl", "hash", now()));
        Activity activity = saveActivity(person, BASE.plus(Duration.ofDays(1)), 4, "Taller");

        mockMvc.perform(post(registrationUrl(activity)).with(csrf()))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        for (Account account : List.of(organization, admin)) {
            mockMvc.perform(post(registrationUrl(activity))
                            .with(user(account.getEmailNormalized()).roles(account.getAccountType().name())).with(csrf()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_ELIGIBLE"));
        }
    }

    @Test
    void apiWritesRequireCsrfAndTokenEndpointDescribesTheExpectedHeader() throws Exception {
        Account person = saveActivePerson("csrf@ejemplo.cl");
        Activity activity = saveActivity(person, BASE.plus(Duration.ofDays(1)), 2, "Taller");

        mockMvc.perform(get("/api/csrf").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.parameterName").value("_csrf"))
                .andExpect(jsonPath("$.token").isNotEmpty());

        mockMvc.perform(post(registrationUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("REQUEST_FORBIDDEN"));
        assertThat(enrollmentRepository.count()).isZero();
    }

    @Test
    void missingUnpublishedAndFullActivitiesAreRejected() throws Exception {
        Account first = saveActivePerson("primera@ejemplo.cl");
        Account second = saveActivePerson("segunda@ejemplo.cl");
        Activity activity = saveActivity(first, BASE.plus(Duration.ofDays(1)), 1, "Actividad llena");

        mockMvc.perform(post("/api/actividades/" + UUID.randomUUID() + "/inscripcion")
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));

        Activity cancelled = saveActivity(first, BASE.plus(Duration.ofDays(1)), 2, "Cancelada");
        jdbcTemplate.update("update activity set status = ? where id = ?", ActivityStatus.CANCELLED.name(), cancelled.getId());
        mockMvc.perform(post(registrationUrl(cancelled)).with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVITY_NOT_PUBLISHED"));

        mockMvc.perform(post(registrationUrl(activity)).with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());
        mockMvc.perform(post(registrationUrl(activity)).with(user(second.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVITY_FULL"));
        assertThat(enrollmentRepository.countByActivity_IdAndStatus(activity.getId(), ActivityEnrollmentStatus.CONFIRMED))
                .isEqualTo(1);
    }

    @Test
    void exactTwoHourCutoffIsClosedAndOneSecondBeforeItIsOpenAcrossOffsets() throws Exception {
        Account person = saveActivePerson("limite@ejemplo.cl");
        Instant exactStart = BASE.plus(Duration.ofHours(2));
        OffsetDateTime startWithDifferentOffset = OffsetDateTime.ofInstant(exactStart, ZoneOffset.ofHours(5));
        Activity exactCutoff = saveActivity(person, startWithDifferentOffset, 2, "Límite exacto");

        mockMvc.perform(post(registrationUrl(exactCutoff))
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"));

        OffsetDateTime oneSecondBeforeCutoff = OffsetDateTime.ofInstant(
                exactStart.plusSeconds(1), ZoneOffset.ofHours(-7));
        Activity openAtRequest = saveActivity(person, oneSecondBeforeCutoff, 2, "Antes del límite");
        mockMvc.perform(post(registrationUrl(openAtRequest))
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());
    }

    @Test
    void concurrentRegistrationsForLastSeatNeverExceedCapacity() throws Exception {
        Account first = saveActivePerson("concurrente1@ejemplo.cl");
        Account second = saveActivePerson("concurrente2@ejemplo.cl");
        Activity activity = saveActivity(first, BASE.plus(Duration.ofDays(1)), 1, "Último cupo");

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> results = List.of(
                    executor.submit(() -> registerConcurrently(first, activity, ready, start)),
                    executor.submit(() -> registerConcurrently(second, activity, ready, start)));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<String> outcomes = new ArrayList<>();
            for (Future<String> result : results) {
                outcomes.add(result.get(10, TimeUnit.SECONDS));
            }
            assertThat(outcomes).containsExactlyInAnyOrder("confirmed", "full");
            assertThat(enrollmentRepository.countByActivity_IdAndStatus(activity.getId(),
                    ActivityEnrollmentStatus.CONFIRMED)).isEqualTo(1);
            assertThat(activityRepository.findById(activity.getId())).get()
                    .extracting(Activity::getCapacity)
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void ownListContainsOnlySessionPersonsEnrollmentsAndCapacityCountsConfirmedRows() throws Exception {
        Account person = saveActivePerson("lista@ejemplo.cl");
        Account other = saveActivePerson("otra@ejemplo.cl");
        Activity activity = saveActivity(person, BASE.plus(Duration.ofDays(1)), 3, "Lista propia");
        mockMvc.perform(post(registrationUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/mi/inscripciones").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].enrollmentId").isNotEmpty())
                .andExpect(jsonPath("$[0].activity.id").value(activity.getId().toString()))
                .andExpect(jsonPath("$[0].occupiedSlots").value(1))
                .andExpect(jsonPath("$[0].availableSlots").value(2))
                .andExpect(jsonPath("$[0].personId").doesNotExist())
                .andExpect(jsonPath("$[0].email").doesNotExist());

        mockMvc.perform(get("/api/mi/inscripciones").with(user(other.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void eligiblePersonCanCancelOwnEnrollmentAndOwnListShowsReleasedCapacity() throws Exception {
        Account person = saveActivePerson("cancelar-propia@ejemplo.cl");
        Activity activity = saveActivity(person, BASE.plus(Duration.ofDays(1)), 2, "Participación cancelable");
        mockMvc.perform(post(registrationUrl(activity))
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());

        mockMvc.perform(post(cancellationUrl(activity))
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.occupiedSlots").value(0))
                .andExpect(jsonPath("$.availableSlots").value(2));

        mockMvc.perform(get("/api/mi/inscripciones")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[0].occupiedSlots").value(0))
                .andExpect(jsonPath("$[0].availableSlots").value(2))
                .andExpect(jsonPath("$[0].needsSoonIndicator").value(false))
                .andExpect(jsonPath("$[0].reminderUnread").value(false));

        assertThat(enrollmentRepository.countByActivity_IdAndStatus(
                activity.getId(), ActivityEnrollmentStatus.CONFIRMED)).isZero();
        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getCapacity, Activity::getStatus)
                .containsExactly(2, ActivityStatus.PUBLISHED);
    }

    @Test
    void cancellationRequiresSessionCsrfAndEligiblePersonalOwner() throws Exception {
        Account person = saveActivePerson("cancelar-dueña@ejemplo.cl");
        Account other = saveActivePerson("cancelar-ajena@ejemplo.cl");
        Account organization = saveActiveOrganization("cancelar-org@ejemplo.cl");
        Account admin = accountRepository.saveAndFlush(
                Account.initialAdmin("cancelar-admin@ejemplo.cl", "hash", now()));
        Activity activity = saveActivity(person, BASE.plus(Duration.ofDays(1)), 3, "Autorización de cancelación");
        enrollmentService.register(person.getEmailNormalized(), activity.getId());

        mockMvc.perform(post(cancellationUrl(activity)).with(csrf()))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post(cancellationUrl(activity))
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REQUEST_FORBIDDEN"));

        for (Account account : List.of(organization, admin)) {
            mockMvc.perform(post(cancellationUrl(activity))
                            .with(user(account.getEmailNormalized()).roles(account.getAccountType().name()))
                            .with(csrf()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_ELIGIBLE"));
        }

        mockMvc.perform(post(cancellationUrl(activity))
                        .with(user(other.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ENROLLMENT_NOT_FOUND"));

        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(person.getId(), activity.getId()))
                .get().extracting(ActivityEnrollment::getStatus).isEqualTo(ActivityEnrollmentStatus.CONFIRMED);
    }

    @Test
    void cancellationAcceptsExactTwoHourInstantAndRejectsOneSecondAfterAcrossOffsets() throws Exception {
        Account exactPerson = saveActivePerson("cancelar-exacto@ejemplo.cl");
        Account latePerson = saveActivePerson("cancelar-tarde@ejemplo.cl");
        Instant startsAt = BASE.plus(Duration.ofHours(8));
        Activity exactActivity = saveActivity(exactPerson,
                OffsetDateTime.ofInstant(startsAt, ZoneOffset.ofHours(5)), 2, "Límite exacto");
        Activity lateActivity = saveActivity(latePerson,
                OffsetDateTime.ofInstant(startsAt, ZoneOffset.ofHours(-7)), 2, "Límite vencido");
        enrollmentService.register(exactPerson.getEmailNormalized(), exactActivity.getId());
        enrollmentService.register(latePerson.getEmailNormalized(), lateActivity.getId());

        clock.setInstant(startsAt.minus(Duration.ofHours(2)));
        mockMvc.perform(post(cancellationUrl(exactActivity))
                        .with(user(exactPerson.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        clock.setInstant(startsAt.minus(Duration.ofHours(2)).plusSeconds(1));
        mockMvc.perform(post(cancellationUrl(lateActivity))
                        .with(user(latePerson.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANCELLATION_CLOSED"));
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(latePerson.getId(), lateActivity.getId()))
                .get().extracting(ActivityEnrollment::getStatus).isEqualTo(ActivityEnrollmentStatus.CONFIRMED);
    }

    @Test
    void missingEnrollmentAndCancelledActivityAreRejectedWithoutChangingConfirmedEnrollment() throws Exception {
        Account person = saveActivePerson("cancelar-error@ejemplo.cl");
        Activity withoutEnrollment = saveActivity(person, BASE.plus(Duration.ofDays(1)), 2, "Sin inscripción");
        mockMvc.perform(post(cancellationUrl(withoutEnrollment))
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ENROLLMENT_NOT_FOUND"));

        Activity cancelled = saveActivity(person, BASE.plus(Duration.ofDays(1)), 2, "Actividad cancelada");
        enrollmentService.register(person.getEmailNormalized(), cancelled.getId());
        jdbcTemplate.update("update activity set status = ? where id = ?",
                ActivityStatus.CANCELLED.name(), cancelled.getId());

        mockMvc.perform(post(cancellationUrl(cancelled))
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVITY_CANCELLED"));
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(person.getId(), cancelled.getId()))
                .get().extracting(ActivityEnrollment::getStatus).isEqualTo(ActivityEnrollmentStatus.CONFIRMED);
        assertThat(enrollmentRepository.countByActivity_IdAndStatus(
                cancelled.getId(), ActivityEnrollmentStatus.CONFIRMED)).isEqualTo(1);
    }

    @Test
    void repeatedCancellationIsIdempotentAndAnotherPersonCanUseTheReleasedSeat() throws Exception {
        Account first = saveActivePerson("primer-cupo@ejemplo.cl");
        Account second = saveActivePerson("segundo-cupo@ejemplo.cl");
        Activity activity = saveActivity(first, BASE.plus(Duration.ofDays(1)), 1, "Cupo liberado");
        enrollmentService.register(first.getEmailNormalized(), activity.getId());

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post(cancellationUrl(activity))
                            .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.occupiedSlots").value(0))
                    .andExpect(jsonPath("$.availableSlots").value(1));
        }

        mockMvc.perform(post(registrationUrl(activity))
                        .with(user(second.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.occupiedSlots").value(1))
                .andExpect(jsonPath("$.availableSlots").value(0));

        assertThat(enrollmentRepository.countByActivity_IdAndStatus(
                activity.getId(), ActivityEnrollmentStatus.CONFIRMED)).isEqualTo(1);
        assertThat(enrollmentRepository.findByPerson_IdAndActivity_Id(first.getId(), activity.getId()))
                .get().extracting(ActivityEnrollment::getStatus).isEqualTo(ActivityEnrollmentStatus.CANCELLED);
        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getCapacity, Activity::getStatus)
                .containsExactly(1, ActivityStatus.PUBLISHED);
    }

    @Test
    void concurrentCancellationRequestsReleaseExactlyOneConfirmedSeat() throws Exception {
        Account first = saveActivePerson("cancelar-paralelo@ejemplo.cl");
        Account second = saveActivePerson("conservar-cupo@ejemplo.cl");
        Activity activity = saveActivity(first, BASE.plus(Duration.ofDays(1)), 2, "Cancelación concurrente");
        enrollmentService.register(first.getEmailNormalized(), activity.getId());
        enrollmentService.register(second.getEmailNormalized(), activity.getId());

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<cl.entrenos.activity.service.ActivityEnrollmentResponse>> results = List.of(
                    executor.submit(() -> cancelConcurrently(first, activity, ready, start)),
                    executor.submit(() -> cancelConcurrently(first, activity, ready, start)));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<cl.entrenos.activity.service.ActivityEnrollmentResponse> responses = new ArrayList<>();
            for (Future<cl.entrenos.activity.service.ActivityEnrollmentResponse> result : results) {
                responses.add(result.get(10, TimeUnit.SECONDS));
            }
            assertThat(responses).allSatisfy(response -> {
                assertThat(response.status()).isEqualTo(ActivityEnrollmentStatus.CANCELLED);
                assertThat(response.occupiedSlots()).isEqualTo(1);
                assertThat(response.availableSlots()).isEqualTo(1);
            });
            assertThat(enrollmentRepository.countByActivity_IdAndStatus(
                    activity.getId(), ActivityEnrollmentStatus.CONFIRMED)).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void cancelledParticipationStopsRemindersAndDoesNotSuppressOtherRevocationEmails() throws Exception {
        Account organization = saveActiveOrganization("org-cancelacion-rf15@ejemplo.cl");
        Account cancelledPerson = saveActivePerson("persona-cancelada-rf15@ejemplo.cl");
        rf21PreferenceService.updateEventReminder(cancelledPerson.getEmailNormalized(), true);
        Account confirmedPerson = saveActivePerson("persona-confirmada-rf15@ejemplo.cl");
        rf21PreferenceService.updateEventReminder(confirmedPerson.getEmailNormalized(), true);
        Instant startsAt = BASE.plus(Duration.ofHours(3));
        Activity activity = saveActivity(organization, startsAt, 3, "Avisos tras cancelar participación");
        enrollmentService.register(cancelledPerson.getEmailNormalized(), activity.getId());
        enrollmentService.register(confirmedPerson.getEmailNormalized(), activity.getId());
        clock.setInstant(startsAt.minus(Duration.ofHours(2)));

        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(cancelledPerson.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(1));
        mockMvc.perform(post(cancellationUrl(activity))
                        .with(user(cancelledPerson.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(cancelledPerson.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(0));
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(confirmedPerson.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(1));

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("update activity set status = ? where id = ?",
                    ActivityStatus.CANCELLED.name(), activity.getId());
            eventPublisher.publishEvent(new OrganizationActivitiesCancelledEvent(
                    organization.getId(), List.of(activity.getId()), now()));
        });

        org.mockito.ArgumentCaptor<SimpleMailMessage> messages =
                org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(messages.capture());
        assertThat(messages.getValue().getTo()).containsExactly(confirmedPerson.getEmailNormalized());
        assertThat(messages.getValue().getText()).contains(activity.getTitle());
        assertThat(messages.getValue().getTo()).doesNotContain(cancelledPerson.getEmailNormalized());
    }

    @Test
    void reminderStartsAtTwoHoursInclusiveCanBeMarkedSeenAndEndsAtActivityStart() throws Exception {
        Account person = saveActivePerson("recordatorio@ejemplo.cl");
        rf21PreferenceService.updateEventReminder(person.getEmailNormalized(), true);
        Instant activityStart = BASE.plus(Duration.ofHours(3));
        Activity activity = saveActivity(person, activityStart, 2, "Próxima actividad");
        mockMvc.perform(post(registrationUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());

        clock.setInstant(activityStart.minus(Duration.ofHours(2)).minusSeconds(1));
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(0));

        clock.setInstant(activityStart.minus(Duration.ofHours(2)));
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(1));
        mockMvc.perform(get("/api/mi/inscripciones").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].needsSoonIndicator").value(true))
                .andExpect(jsonPath("$[0].reminderUnread").value(true));

        mockMvc.perform(post("/api/mi/inscripciones/recordatorios/vistos")
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedCount").value(1));
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(0));

        clock.setInstant(activityStart.minus(Duration.ofHours(1)));
        mockMvc.perform(get("/api/mi/inscripciones").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].needsSoonIndicator").value(true))
                .andExpect(jsonPath("$[0].reminderUnread").value(false));

        clock.setInstant(activityStart);
        mockMvc.perform(get("/api/mi/inscripciones")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].needsSoonIndicator").value(false))
                .andExpect(jsonPath("$[0].reminderUnread").value(false));
    }

    @Test
    void markingCurrentRemindersDoesNotMarkFutureWindowThatBecomesPendingLater() throws Exception {
        Account person = saveActivePerson("recordatorios-varios@ejemplo.cl");
        rf21PreferenceService.updateEventReminder(person.getEmailNormalized(), true);
        Instant firstStart = BASE.plus(Duration.ofHours(3));
        Instant laterStart = BASE.plus(Duration.ofHours(5));
        Activity first = saveActivity(person, firstStart, 2, "Primer recordatorio");
        Activity later = saveActivity(person, laterStart, 2, "Recordatorio posterior");
        mockMvc.perform(post(registrationUrl(first)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());
        mockMvc.perform(post(registrationUrl(later)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());

        clock.setInstant(firstStart.minus(Duration.ofHours(2)));
        mockMvc.perform(post("/api/mi/inscripciones/recordatorios/vistos")
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedCount").value(1));
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(0));

        clock.setInstant(laterStart.minus(Duration.ofHours(2)));
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(1));
        mockMvc.perform(get("/api/mi/inscripciones").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reminderUnread").value(false))
                .andExpect(jsonPath("$[1].reminderUnread").value(true));
    }

    @Test
    void cancelledActivitiesAndCancelledEnrollmentsDoNotProduceReminderIndicators() throws Exception {
        Account person = saveActivePerson("cancelado@ejemplo.cl");
        rf21PreferenceService.updateEventReminder(person.getEmailNormalized(), true);
        Instant activityStart = BASE.plus(Duration.ofHours(3));
        Activity activity = saveActivity(person, activityStart, 2, "Actividad cancelada");
        mockMvc.perform(post(registrationUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isCreated());
        clock.setInstant(activityStart.minus(Duration.ofHours(1)));

        jdbcTemplate.update("update activity set status = ? where id = ?", ActivityStatus.CANCELLED.name(), activity.getId());
        assertReminderIsAbsent(person);

        jdbcTemplate.update("update activity set status = ? where id = ?", ActivityStatus.PUBLISHED.name(), activity.getId());
        ActivityEnrollment enrollment = enrollmentRepository.findByPerson_IdAndActivity_Id(person.getId(), activity.getId())
                .orElseThrow();
        enrollment.markCancelled(now());
        enrollmentRepository.saveAndFlush(enrollment);
        assertReminderIsAbsent(person);
    }

    @Test
    void organizationRevocationEmailsAreGroupedPerPersonAndExcludeUnenrolledOrCancelledPeople() {
        Account organization = saveActiveOrganization("org-revocada@ejemplo.cl");
        Account firstPerson = saveActivePerson("persona-uno@ejemplo.cl");
        Account secondPerson = saveActivePerson("persona-dos@ejemplo.cl");
        Account cancelledPerson = saveActivePerson("persona-cancelada@ejemplo.cl");
        Activity first = saveActivity(organization, BASE.plus(Duration.ofDays(1)), 5, "Actividad A");
        Activity second = saveActivity(organization, BASE.plus(Duration.ofDays(2)), 5, "Actividad B");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(firstPerson, first, now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(firstPerson, second, now()));
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(secondPerson, first, now()));
        ActivityEnrollment cancelled = enrollmentRepository.saveAndFlush(
                new ActivityEnrollment(cancelledPerson, second, now()));
        cancelled.markCancelled(now());
        enrollmentRepository.saveAndFlush(cancelled);

        jdbcTemplate.update("update activity set status = ? where id in (?, ?)",
                ActivityStatus.CANCELLED.name(), first.getId(), second.getId());
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        transactionTemplate.executeWithoutResult(status -> eventPublisher.publishEvent(
                new OrganizationActivitiesCancelledEvent(organization.getId(), List.of(first.getId(), second.getId()), now())));

        org.mockito.ArgumentCaptor<SimpleMailMessage> messages = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, times(2)).send(messages.capture());
        assertThat(messages.getAllValues()).anySatisfy(message -> {
            assertThat(message.getTo()).containsExactly(firstPerson.getEmailNormalized());
            assertThat(message.getText()).contains("Actividad A", "Actividad B");
        });
        assertThat(messages.getAllValues()).anySatisfy(message -> {
            assertThat(message.getTo()).containsExactly(secondPerson.getEmailNormalized());
            assertThat(message.getText()).contains("Actividad A");
        });
        assertThat(messages.getAllValues()).noneSatisfy(message ->
                assertThat(message.getTo()).contains(cancelledPerson.getEmailNormalized()));
    }

    @Test
    void failedRevocationEmailDoesNotRollBackCommittedActivityCancellation() {
        Account organization = saveActiveOrganization("org-mail-falla@ejemplo.cl");
        Account person = saveActivePerson("persona-mail-falla@ejemplo.cl");
        Activity activity = saveActivity(organization, BASE.plus(Duration.ofDays(1)), 2, "Actividad con correo fallido");
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(person, activity, now()));
        doThrow(new MailSendException("SMTP detail must not escape the listener"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        assertThatCode(() -> transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("update activity set status = ? where id = ?",
                    ActivityStatus.CANCELLED.name(), activity.getId());
            eventPublisher.publishEvent(new OrganizationActivitiesCancelledEvent(
                    organization.getId(), List.of(activity.getId()), now()));
        })).doesNotThrowAnyException();

        assertThat(activityRepository.findById(activity.getId())).get()
                .extracting(Activity::getStatus)
                .isEqualTo(ActivityStatus.CANCELLED);
    }

    private String registerConcurrently(Account person, Activity activity,
                                        CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("No se liberó la barrera de inicio.");
        }
        try {
            enrollmentService.register(person.getEmailNormalized(), activity.getId());
            return "confirmed";
        } catch (ActivityFullException exception) {
            return "full";
        }
    }

    private cl.entrenos.activity.service.ActivityEnrollmentResponse cancelConcurrently(
            Account person, Activity activity, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("No se liberó la barrera de inicio.");
        }
        return enrollmentService.cancelParticipation(person.getEmailNormalized(), activity.getId());
    }

    private void assertReminderIsAbsent(Account person) throws Exception {
        mockMvc.perform(get("/api/mi/inscripciones/recordatorios")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(0));
        mockMvc.perform(get("/api/mi/inscripciones").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].needsSoonIndicator").value(false))
                .andExpect(jsonPath("$[0].reminderUnread").value(false));
    }

    private Account saveActivePerson(String email) {
        OffsetDateTime now = now();
        Account account = Account.pendingPerson(email, "hash", now);
        account.applyAdminDecision(ReviewDecision.APPROVE, now);
        account.markEmailVerified(now);
        return accountRepository.saveAndFlush(account);
    }

    private Account saveActiveOrganization(String email) {
        Account account = Account.pendingOrganization(email, "hash", now());
        account.applyOrganizationDecision(ReviewDecision.APPROVE);
        return accountRepository.saveAndFlush(account);
    }

    private Activity saveActivity(Account creator, Instant startsAt, int capacity, String title) {
        return saveActivity(creator, OffsetDateTime.ofInstant(startsAt, ZoneOffset.UTC), capacity, title);
    }

    private Activity saveActivity(Account creator, OffsetDateTime startsAt, int capacity, String title) {
        return activityRepository.saveAndFlush(new Activity(creator, title, "Socialización", null,
                startsAt, 60, capacity, "Centro comunitario", Set.of(), now()));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static String registrationUrl(Activity activity) {
        return "/api/actividades/" + activity.getId() + "/inscripcion";
    }

    private static String cancellationUrl(Activity activity) {
        return "/api/mi/inscripciones/" + activity.getId() + "/cancelacion";
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EnrollmentClockConfiguration {
        @Bean
        @Primary
        MutableClock activityEnrollmentTestClock() {
            return new MutableClock(BASE);
        }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> currentInstant;
        private final ZoneId zone;

        private MutableClock(Instant initialInstant) {
            this(new AtomicReference<>(initialInstant), ZoneOffset.UTC);
        }

        private MutableClock(AtomicReference<Instant> currentInstant, ZoneId zone) {
            this.currentInstant = currentInstant;
            this.zone = zone;
        }

        void setInstant(Instant instant) {
            currentInstant.set(instant);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId requestedZone) {
            return new MutableClock(currentInstant, requestedZone);
        }

        @Override
        public Instant instant() {
            return currentInstant.get();
        }
    }
}
