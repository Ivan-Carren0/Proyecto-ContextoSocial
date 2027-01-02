package cl.entrenos.plan;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.NotificationPreferenceRepository;
import cl.entrenos.account.service.NotificationPreferenceService;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.plan.domain.GoalProgressEvent;
import cl.entrenos.plan.domain.GoalProgressEventType;
import cl.entrenos.plan.event.FriendshipAcceptedEvent;
import cl.entrenos.plan.persistence.GoalProgressEventRepository;
import cl.entrenos.plan.service.PersonalPlanService;
import cl.entrenos.trust.domain.Friendship;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.persistence.FriendshipRepository;

import jakarta.servlet.http.Cookie;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PersonalPlanIntegrationTest.ClockConfiguration.class)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:rf20-plan-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class PersonalPlanIntegrationTest {

    private static final Instant BASE =
            Instant.parse("2026-12-31T12:00:00Z");

    private static final String PASSWORD = "ClavePrueba2026!";

    private static final String PLAN_URL = "/api/me/plan";

    private static final String PREFERENCES_URL =
            "/api/me/notifications/preferences";

    private static final String PRIVATE_SUPPORT =
            "Necesidad privada RF20";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private ActivityRepository activityRepository;

    @Autowired
    private ActivityEnrollmentRepository enrollmentRepository;

    @Autowired
    private GoalProgressEventRepository progressRepository;

    @Autowired
    private FriendshipRepository friendshipRepository;

    @Autowired
    private NotificationPreferenceRepository preferenceRepository;

    @Autowired
    private PersonalPlanService planService;

    @Autowired
    private NotificationPreferenceService preferenceService;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MutableClock clock;

    private Account person;
    private Account creator;
    private Account outsider;
    private String passwordHash;

    @BeforeEach
    void setUp() {

        clock.setInstant(BASE);

        passwordHash = passwordEncoder.encode(PASSWORD);

        person = createPerson(
                "Persona titular",
                "Participar en nuevas actividades"
        );

        creator = createPerson(
                "Persona organizadora",
                null
        );

        outsider = createPerson(
                "Persona externa",
                "Objetivo privado de otra persona"
        );
    }

    @Test
    void flywayAppliesV1ThroughV21AndCreatesRequiredTables() {

        List<String> versions = jdbcTemplate.queryForList("""
                SELECT version
                FROM flyway_schema_history
                WHERE success = true
                  AND version IS NOT NULL
                ORDER BY installed_rank
                """, String.class);

        assertThat(versions).containsExactly(
                "1", "2", "3", "4", "5",
                "6", "7", "8", "9", "10",
                "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21"
        );

        Integer tables = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.tables
                WHERE lower(table_name) IN (
                    'goal_progress_event',
                    'notification_preference'
                )
                """, Integer.class);

        assertThat(tables).isEqualTo(2);
    }

    @Test
    void personalPlanReturnsGoalAndEmptyProgress() throws Exception {

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personalGoal")
                        .value("Participar en nuevas actividades"))
                .andExpect(jsonPath("$.completedActivities")
                        .value(0))
                .andExpect(jsonPath("$.acceptedFriendships")
                        .value(0))
                .andExpect(jsonPath("$.eventReminderEnabled")
                        .value(false))
                .andExpect(jsonPath("$.upcomingActivities")
                        .isEmpty());
    }

    @Test
    void planOnlyShowsOwnUpcomingActivitiesInChronologicalOrder()
            throws Exception {

        Activity secondActivity = createActivity(
                "Actividad posterior",
                BASE.plus(5, ChronoUnit.HOURS)
        );

        Activity firstActivity = createActivity(
                "Actividad anterior",
                BASE.plus(3, ChronoUnit.HOURS)
        );

        Activity privateActivity = createActivity(
                "Actividad de otra persona",
                BASE.plus(4, ChronoUnit.HOURS)
        );

        enroll(person, secondActivity);
        enroll(person, firstActivity);
        enroll(outsider, privateActivity);

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upcomingActivities",
                        hasSize(2)))
                .andExpect(jsonPath("$.upcomingActivities[0].title")
                        .value("Actividad anterior"))
                .andExpect(jsonPath("$.upcomingActivities[1].title")
                        .value("Actividad posterior"))
                .andExpect(content().string(
                        not(containsString("Actividad de otra persona"))
                ));
    }

    @Test
    void cancelledEnrollmentIsExcludedFromPlanAndProgress() {

        Activity activity = createActivity(
                "Actividad cancelada",
                BASE.plus(4, ChronoUnit.HOURS)
        );

        ActivityEnrollment enrollment = enroll(person, activity);

        enrollment.markCancelled(now());

        enrollmentRepository.saveAndFlush(enrollment);

        var initialPlan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(initialPlan.upcomingActivities()).isEmpty();

        clock.setInstant(BASE.plus(6, ChronoUnit.HOURS));

        var finalPlan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(finalPlan.completedActivities()).isZero();

        assertThat(progressRepository.countByPerson_Id(
                person.getId()
        )).isZero();
    }

    @Test
    void cancelledActivityDoesNotGenerateProgress() {

        Activity activity = createActivity(
                "Actividad suspendida",
                BASE.plus(2, ChronoUnit.DAYS)
        );

        enroll(person, activity);

        activity.cancelByCreator();

        activityRepository.saveAndFlush(activity);

        var initialPlan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(initialPlan.upcomingActivities()).isEmpty();

        clock.setInstant(BASE.plus(3, ChronoUnit.DAYS));

        var finalPlan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(finalPlan.completedActivities()).isZero();
    }

    @Test
    void activityGeneratesProgressOnlyAtScheduledEnd() {

        Activity activity = createActivity(
                "Actividad con duración",
                BASE.plus(3, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        clock.setInstant(
                BASE.plus(4, ChronoUnit.HOURS)
                        .minusSeconds(1)
        );

        var beforeEnd = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(beforeEnd.completedActivities()).isZero();

        clock.setInstant(BASE.plus(4, ChronoUnit.HOURS));

        var afterEnd = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(afterEnd.completedActivities()).isEqualTo(1);

        List<GoalProgressEvent> events = progressRepository
                .findAllByPerson_IdOrderByOccurredAtDesc(
                        person.getId()
                );

        assertThat(events).hasSize(1);

        assertThat(events.getFirst().getOccurredAt().toInstant())
                .isEqualTo(BASE.plus(4, ChronoUnit.HOURS));

        assertThat(events.getFirst().getSourceId())
                .isEqualTo(activity.getId());
    }

    @Test
    void repeatedPlanQueriesDoNotDuplicateProgress() {

        Activity activity = createActivity(
                "Actividad completada",
                BASE.minus(3, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        for (int i = 0; i < 5; i++) {

            var plan = planService.getPersonalPlan(
                    person.getEmailNormalized()
            );

            assertThat(plan.completedActivities())
                    .isEqualTo(1);
        }

        long count = progressRepository
                .countByPerson_IdAndEventType(
                        person.getId(),
                        GoalProgressEventType.ACTIVITY_COMPLETED
                );

        assertThat(count).isEqualTo(1);
    }

    @Test
    void databaseRejectsDuplicateProgressEvents() {

        UUID activityId = UUID.randomUUID();

        GoalProgressEvent first =
                GoalProgressEvent.activityCompleted(
                        person,
                        activityId,
                        now().minusHours(1),
                        now()
                );

        GoalProgressEvent duplicate =
                GoalProgressEvent.activityCompleted(
                        person,
                        activityId,
                        now().minusHours(1),
                        now()
                );

        progressRepository.saveAndFlush(first);

        assertThatThrownBy(() ->
                progressRepository.saveAndFlush(duplicate)
        ).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(progressRepository.countByPerson_Id(
                person.getId()
        )).isEqualTo(1);
    }

    @Test
    void reminderPreferencesAreDisabledByDefault()
            throws Exception {

        mockMvc.perform(
                        get(PREFERENCES_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventReminderEnabled")
                        .value(false))
                .andExpect(jsonPath("$.nearbyEnabled")
                        .value(false));
    }

    @Test
    void personCanEnableAndDisableReminders()
            throws Exception {

        mockMvc.perform(
                        patch(PREFERENCES_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                {
                                    "eventReminderEnabled": true
                                }
                                """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventReminderEnabled")
                        .value(true));

        assertThat(preferenceRepository
                .findEventReminderEnabledByPersonId(
                        person.getId()
                )).contains(true);

        mockMvc.perform(
                        patch(PREFERENCES_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                {
                                    "eventReminderEnabled": false
                                }
                                """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventReminderEnabled")
                        .value(false));

        assertThat(preferenceRepository
                .findEventReminderEnabledByPersonId(
                        person.getId()
                )).contains(false);
    }

    @Test
    void reminderPreferenceDoesNotModifyNearbyPreference() {

        preferenceService.updateEventReminder(
                person.getEmailNormalized(),
                true
        );

        var preference = preferenceRepository
                .findById(person.getId())
                .orElseThrow();

        preference.updateNearbyNotifications(true, now());

        preferenceRepository.saveAndFlush(preference);

        preferenceService.updateEventReminder(
                person.getEmailNormalized(),
                false
        );

        var result = preferenceService.getPreferences(
                person.getEmailNormalized()
        );

        assertThat(result.eventReminderEnabled()).isFalse();
        assertThat(result.nearbyEnabled()).isTrue();
    }

    @Test
    void reminderAppearsExactlyTwoHoursBeforeActivity() {

        Activity activity = createActivity(
                "Actividad próxima",
                BASE.plus(3, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        preferenceService.updateEventReminder(
                person.getEmailNormalized(),
                true
        );

        clock.setInstant(
                BASE.plus(1, ChronoUnit.HOURS)
                        .minusSeconds(1)
        );

        var beforeWindow = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(beforeWindow.upcomingActivities()
                .getFirst().reminderDot()).isFalse();

        clock.setInstant(BASE.plus(1, ChronoUnit.HOURS));

        var insideWindow = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(insideWindow.upcomingActivities()
                .getFirst().reminderDot()).isTrue();

        clock.setInstant(BASE.plus(3, ChronoUnit.HOURS));

        var started = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(started.upcomingActivities()).isEmpty();
    }

    @Test
    void disabledReminderDoesNotShowRedDot() {

        Activity activity = createActivity(
                "Actividad sin recordatorio",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        var plan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(plan.upcomingActivities()).hasSize(1);

        assertThat(plan.upcomingActivities()
                .getFirst().reminderDot()).isFalse();
    }

    @Test
    void cancelledActivityImmediatelyRemovesReminder() {

        Activity activity = createActivity(
                "Actividad próxima a cancelar",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        preferenceService.updateEventReminder(
                person.getEmailNormalized(),
                true
        );

        var beforeCancellation = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(beforeCancellation.upcomingActivities()
                .getFirst().reminderDot()).isTrue();

        activity.cancelByCreator();

        activityRepository.saveAndFlush(activity);

        var afterCancellation = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(afterCancellation.upcomingActivities())
                .isEmpty();
    }

    @Test
    void anonymousUserCannotAccessPersonalPlan()
            throws Exception {

        mockMvc.perform(get(PLAN_URL))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get(PREFERENCES_URL))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/mi-plan"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void organizationCannotAccessPersonalPlan()
            throws Exception {

        Account organization = Account.pendingOrganization(
                randomEmail(),
                passwordHash,
                now()
        );

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE
        );

        organization = accountRepository.saveAndFlush(
                organization
        );

        mockMvc.perform(
                get(PLAN_URL)
                        .with(user(organization.getEmailNormalized())
                                .roles("ORGANIZATION"))
        ).andExpect(status().isForbidden());

        mockMvc.perform(
                get(PREFERENCES_URL)
                        .with(user(organization.getEmailNormalized())
                                .roles("ORGANIZATION"))
        ).andExpect(status().isForbidden());
    }

    @Test
    void personalPlanDoesNotExposePrivateSupportNeeds()
            throws Exception {

        Activity activity = createActivity(
                "Actividad con privacidad",
                BASE.plus(5, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supportNeeds")
                        .doesNotExist())
                .andExpect(content().string(
                        not(containsString(PRIVATE_SUPPORT))
                ))
                .andExpect(content().string(
                        not(containsString(
                                "Objetivo privado de otra persona"
                        ))
                ));
    }

    @Test
    void updatingPreferencesRequiresCsrf()
            throws Exception {

        mockMvc.perform(
                patch(PREFERENCES_URL)
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "eventReminderEnabled": true
                                }
                                """)
        ).andExpect(status().isForbidden());

        assertThat(preferenceService.getPreferences(
                person.getEmailNormalized()
        ).eventReminderEnabled()).isFalse();
    }

    @Test
    void missingReminderValueIsRejected()
            throws Exception {

        mockMvc.perform(
                patch(PREFERENCES_URL)
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        ).andExpect(status().isBadRequest());
    }

    @Test
    void friendshipEventRegistersProgressForBothPeopleOnlyOnce() {

        Friendship friendship = requestFriendship(person, outsider);
        OffsetDateTime acceptedAt = now();
        friendship.accept(outsider, acceptedAt);
        friendshipRepository.saveAndFlush(friendship);

        FriendshipAcceptedEvent event =
                new FriendshipAcceptedEvent(
                        friendship.getId(),
                        person.getId(),
                        outsider.getId(),
                        acceptedAt.toInstant()
                );

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            eventPublisher.publishEvent(event);
        });

        transaction.executeWithoutResult(status -> {
            eventPublisher.publishEvent(event);
        });

        assertThat(progressRepository
                .countByPerson_IdAndEventType(
                        person.getId(),
                        GoalProgressEventType.FRIENDSHIP_ACCEPTED
                )).isEqualTo(1);

        assertThat(progressRepository
                .countByPerson_IdAndEventType(
                        outsider.getId(),
                        GoalProgressEventType.FRIENDSHIP_ACCEPTED
                )).isEqualTo(1);

        assertThat(progressRepository
                .findAllByPerson_IdOrderByOccurredAtDesc(person.getId())
                .getFirst()
                .getSourceId()).isEqualTo(friendship.getId());

        var plan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(plan.acceptedFriendships()).isEqualTo(1);
        assertThat(plan.completedActivities()).isZero();
    }

    @Test
    void friendshipEventAcceptsNanosecondDifferenceFromPersistedTimestamp() {

        Friendship friendship = requestFriendship(person, outsider);
        OffsetDateTime persistedAcceptedAt = now()
                .minusSeconds(1)
                .withNano(123_456_000);
        friendship.accept(outsider, persistedAcceptedAt);
        friendshipRepository.saveAndFlush(friendship);

        var canonicalFriendship = friendshipRepository
                .findAcceptanceById(friendship.getId())
                .orElseThrow();
        Instant canonicalAcceptedAt = canonicalFriendship
                .getAcceptedAt()
                .toInstant();
        Instant eventAcceptedAt = canonicalAcceptedAt.plusNanos(789);

        FriendshipAcceptedEvent event = new FriendshipAcceptedEvent(
                friendship.getId(),
                person.getId(),
                outsider.getId(),
                eventAcceptedAt
        );

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status ->
                        eventPublisher.publishEvent(event));

        assertThat(progressRepository
                .countByPerson_IdAndEventType(
                        person.getId(),
                        GoalProgressEventType.FRIENDSHIP_ACCEPTED
                )).isEqualTo(1);
        assertThat(progressRepository
                .countByPerson_IdAndEventType(
                        outsider.getId(),
                        GoalProgressEventType.FRIENDSHIP_ACCEPTED
                )).isEqualTo(1);
        assertThat(progressRepository
                .findAllByPerson_IdOrderByOccurredAtDesc(person.getId())
                .getFirst()
                .getOccurredAt()
                .toInstant())
                .isEqualTo(canonicalAcceptedAt);
    }

    @Test
    void friendshipProgressRollsBackWithOriginalTransaction() {

        Friendship friendship = requestFriendship(person, outsider);
        UUID friendshipId = friendship.getId();
        OffsetDateTime acceptedAt = now();

        FriendshipAcceptedEvent event =
                new FriendshipAcceptedEvent(
                        friendshipId,
                        person.getId(),
                        outsider.getId(),
                        acceptedAt.toInstant()
                );

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            Friendship pending = friendshipRepository
                    .findById(friendshipId)
                    .orElseThrow();
            pending.accept(outsider, acceptedAt);
            friendshipRepository.saveAndFlush(pending);

            eventPublisher.publishEvent(event);

            status.setRollbackOnly();
        });

        assertThat(progressRepository
                .countByPerson_IdAndEventType(
                        person.getId(),
                        GoalProgressEventType.FRIENDSHIP_ACCEPTED
                )).isZero();

        assertThat(progressRepository
                .countByPerson_IdAndEventType(
                        outsider.getId(),
                        GoalProgressEventType.FRIENDSHIP_ACCEPTED
                )).isZero();

        var rolledBackFriendship = friendshipRepository
                .findAcceptanceById(friendshipId)
                .orElseThrow();
        assertThat(rolledBackFriendship.getState())
                .isEqualTo(FriendshipState.PENDING);
        assertThat(rolledBackFriendship.getAcceptedAt()).isNull();
    }

    @Test
    void friendshipProgressRejectsMissingPendingAndDeclinedSources() {

        Friendship pending = requestFriendship(person, creator);

        assertEventRejected(new FriendshipAcceptedEvent(
                UUID.randomUUID(),
                person.getId(),
                creator.getId(),
                now().toInstant()
        ));

        assertEventRejected(new FriendshipAcceptedEvent(
                pending.getId(),
                person.getId(),
                creator.getId(),
                now().toInstant()
        ));

        Friendship accepted = requestFriendship(creator, outsider);
        OffsetDateTime acceptedAt = now();
        accepted.accept(outsider, acceptedAt);
        friendshipRepository.saveAndFlush(accepted);

        assertEventRejected(new FriendshipAcceptedEvent(
                accepted.getId(),
                person.getId(),
                creator.getId(),
                acceptedAt.toInstant()
        ));

        assertEventRejected(new FriendshipAcceptedEvent(
                accepted.getId(),
                creator.getId(),
                outsider.getId(),
                // 1,001 ns equivale a 1.001 µs y excede la tolerancia.
                acceptedAt.toInstant().plusNanos(1_001)
        ));

        Friendship declined = requestFriendship(person, outsider);
        declined.decline(outsider);
        friendshipRepository.saveAndFlush(declined);

        assertEventRejected(new FriendshipAcceptedEvent(
                declined.getId(),
                person.getId(),
                outsider.getId(),
                now().toInstant()
        ));

        assertThat(progressRepository.countByPerson_Id(person.getId()))
                .isZero();
        assertThat(progressRepository.countByPerson_Id(creator.getId()))
                .isZero();
        assertThat(progressRepository.countByPerson_Id(outsider.getId()))
                .isZero();
    }

    @Test
    void friendshipProgressRejectsAnIneligibleParticipant() {

        Account pendingPerson = createPendingPerson();
        Friendship friendship = requestFriendship(person, pendingPerson);
        OffsetDateTime acceptedAt = now();
        friendship.accept(pendingPerson, acceptedAt);
        friendshipRepository.saveAndFlush(friendship);

        assertEventRejected(new FriendshipAcceptedEvent(
                friendship.getId(),
                person.getId(),
                pendingPerson.getId(),
                acceptedAt.toInstant()
        ));

        assertThat(progressRepository.countByPerson_Id(person.getId()))
                .isZero();
        assertThat(progressRepository.countByPerson_Id(pendingPerson.getId()))
                .isZero();
    }

    @Test
    void planPageDisplaysUpcomingActivityAndRedDot()
            throws Exception {

        Activity activity = createActivity(
                "Taller de lectura",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        preferenceService.updateEventReminder(
                person.getEmailNormalized(),
                true
        );

        mockMvc.perform(
                        get("/mi-plan")
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(view().name("plan/plan"))
                .andExpect(content().string(
                        containsString("Taller de lectura")
                ))
                .andExpect(content().string(
                        containsString("plan-reminder-dot")
                ))
                .andExpect(content().string(
                        containsString("Participar en nuevas actividades")
                ))
                .andExpect(content().string(
                        containsString("/mi-plan/recordatorios")
                ));
    }

    @Test
    @DirtiesContext(
            methodMode = DirtiesContext.MethodMode.BEFORE_METHOD
    )
    void planFormUsesRealCsrfTokenAndAuthenticatedSession()
            throws Exception {

        MvcResult loginPage = mockMvc.perform(
                        get("/login")
                )
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCsrfCookie = loginPage.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(loginCsrfCookie).isNotNull();

        String loginToken = extractCsrfToken(
                loginPage.getResponse().getContentAsString()
        );

        MvcResult loginResult = mockMvc.perform(
                        post("/login")
                                .cookie(loginCsrfCookie)
                                .param("_csrf", loginToken)
                                .param("username",
                                        person.getEmailNormalized())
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
                        get("/mi-plan")
                                .cookie(authCookie)
                )
                .andExpect(status().isOk())
                .andExpect(view().name("plan/plan"))
                .andReturn();

        Cookie formCsrfCookie = form.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(formCsrfCookie).isNotNull();

        String html = form.getResponse().getContentAsString();

        Matcher formMatcher = Pattern.compile(
                "<form[^>]*action=\"/mi-plan/recordatorios\"[^>]*>"
                        + "(.*?)</form>",
                Pattern.DOTALL
        ).matcher(html);

        assertThat(formMatcher.find()).isTrue();

        String formToken = extractCsrfToken(
                formMatcher.group(1)
        );

        mockMvc.perform(
                post("/mi-plan/recordatorios")
                        .cookie(authCookie, formCsrfCookie)
                        .param("enabled", "true")
        ).andExpect(status().isForbidden());

        mockMvc.perform(
                        post("/mi-plan/recordatorios")
                                .cookie(authCookie, formCsrfCookie)
                                .param("_csrf", formToken)
                                .param("enabled", "true")
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/mi-plan"));

        assertThat(preferenceService.getPreferences(
                person.getEmailNormalized()
        ).eventReminderEnabled()).isTrue();
    }

    private Account createPerson(
            String displayName,
            String personalGoal
    ) {

        OffsetDateTime createdAt = now().minusDays(30);

        Account account = Account.pendingPerson(
                randomEmail(),
                passwordHash,
                createdAt
        );

        account.attachPersonProfile(
                new PersonProfile(
                        displayName,
                        1980,
                        personalGoal,
                        "Temuco",
                        Set.of("Lectura"),
                        TextSize.STANDARD,
                        PRIVATE_SUPPORT
                )
        );

        account.applyAdminDecision(
                ReviewDecision.APPROVE,
                createdAt
        );

        account.markEmailVerified(createdAt);

        return accountRepository.saveAndFlush(account);
    }

    private Account createPendingPerson() {

        OffsetDateTime createdAt = now().minusDays(30);
        Account account = Account.pendingPerson(
                randomEmail(),
                passwordHash,
                createdAt
        );
        account.attachPersonProfile(
                new PersonProfile(
                        "Persona pendiente",
                        1980,
                        null,
                        "Temuco",
                        Set.of("Lectura"),
                        TextSize.STANDARD,
                        PRIVATE_SUPPORT
                )
        );

        return accountRepository.saveAndFlush(account);
    }

    private Friendship requestFriendship(
            Account requester,
            Account addressee
    ) {

        return friendshipRepository.saveAndFlush(
                Friendship.request(requester, addressee, now())
        );
    }

    private void assertEventRejected(
            FriendshipAcceptedEvent event
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(
                status -> eventPublisher.publishEvent(event)
        )).isInstanceOf(IllegalStateException.class);
    }

    private Activity createActivity(
            String title,
            Instant startsAt
    ) {

        OffsetDateTime start = OffsetDateTime.ofInstant(
                startsAt,
                ZoneOffset.UTC
        );

        return activityRepository.saveAndFlush(
                new Activity(
                        creator,
                        title,
                        "Socialización",
                        "Actividad para pruebas RF20",
                        start,
                        60,
                        20,
                        "Centro comunitario",
                        Set.of(),
                        start.minusDays(3)
                )
        );
    }

    private ActivityEnrollment enroll(
            Account account,
            Activity activity
    ) {

        return enrollmentRepository.saveAndFlush(
                new ActivityEnrollment(
                        account,
                        activity,
                        activity.getStartsAt().minusDays(2)
                )
        );
    }

    private OffsetDateTime now() {

        return OffsetDateTime.ofInstant(
                clock.instant(),
                ZoneOffset.UTC
        );
    }

    private String randomEmail() {

        return UUID.randomUUID() + "@ejemplo.cl";
    }

    private String extractCsrfToken(String html) {

        Matcher matcher = Pattern.compile(
                "name\\s*=\\s*\"_csrf\"\\s+value\\s*=\\s*\"([^\"]+)\""
        ).matcher(html);

        assertThat(matcher.find()).isTrue();

        return matcher.group(1);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        MutableClock personalPlanTestClock() {

            return new MutableClock(BASE);
        }
    }

    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        MutableClock(Instant instant) {

            this(
                    new AtomicReference<>(instant),
                    ZoneOffset.UTC
            );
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
