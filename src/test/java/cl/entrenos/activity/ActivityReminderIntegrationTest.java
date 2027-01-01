package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.NotificationPreferenceService;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.ActivityManagementService;
import cl.entrenos.plan.service.PersonalPlanService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ActivityReminderIntegrationTest.ClockConfiguration.class)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:rf21-reminder-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class ActivityReminderIntegrationTest {

    private static final Instant BASE =
            Instant.parse("2026-12-31T12:00:00Z");

    private static final String MANAGEMENT_URL =
            "/api/mi/actividades";

    private static final String ENROLLMENTS_URL =
            "/api/mi/inscripciones";

    private static final String REMINDERS_URL =
            "/api/mi/inscripciones/recordatorios";

    private static final String PLAN_URL =
            "/api/me/plan";

    private static final String MANAGEMENT_PAGE =
            "/mis-actividades";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private ActivityRepository activityRepository;

    @Autowired
    private ActivityEnrollmentRepository enrollmentRepository;

    @Autowired
    private OrganizationProfileRepository organizationRepository;

    @Autowired
    private ActivityManagementService managementService;

    @Autowired
    private PersonalPlanService planService;

    @Autowired
    private NotificationPreferenceService preferenceService;

    @Autowired
    private MutableClock clock;

    @MockitoBean
    private JavaMailSender mailSender;

    private Account person;
    private Account creator;
    private Account outsider;

    @BeforeEach
    void setUp() {

        clock.setInstant(BASE);

        person = createPerson("Persona inscrita");

        creator = createPerson("Persona creadora");

        outsider = createPerson("Persona externa");
    }

    @Test
    void creatorReminderStartsExactlyTwentyFourHoursBeforeActivity() {

        createActivity(
                creator,
                "Actividad RF21",
                BASE.plus(30, ChronoUnit.HOURS)
        );

        clock.setInstant(
                BASE.plus(6, ChronoUnit.HOURS)
                        .minusSeconds(1)
        );

        var before = managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        assertThat(before).hasSize(1);

        assertThat(before.getFirst().reminderDot())
                .isFalse();

        clock.setInstant(
                BASE.plus(6, ChronoUnit.HOURS)
        );

        var inside = managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        assertThat(inside.getFirst().reminderDot())
                .isTrue();
    }

    @Test
    void creatorReminderDisappearsAtActivityStart() {

        createActivity(
                creator,
                "Actividad próxima",
                BASE.plus(5, ChronoUnit.HOURS)
        );

        var before = managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        assertThat(before.getFirst().reminderDot())
                .isTrue();

        clock.setInstant(
                BASE.plus(5, ChronoUnit.HOURS)
        );

        var started = managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        assertThat(started.getFirst().reminderDot())
                .isFalse();
    }

    @Test
    void creatorReminderDisappearsAfterCancellation() {

        Activity activity = createActivity(
                creator,
                "Actividad cancelable",
                BASE.plus(24, ChronoUnit.HOURS)
        );

        var before = managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        assertThat(before.getFirst().reminderDot())
                .isTrue();

        var cancelled = managementService.cancelOwnActivity(
                creator.getEmailNormalized(),
                activity.getId()
        );

        assertThat(cancelled.reminderDot()).isFalse();

        var after = managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        assertThat(after.getFirst().reminderDot())
                .isFalse();
    }

    @Test
    void creatorReminderDoesNotRequirePersonalPreference() {

        createActivity(
                creator,
                "Actividad sin preferencia",
                BASE.plus(12, ChronoUnit.HOURS)
        );

        preferenceService.updateEventReminder(
                creator.getEmailNormalized(),
                false
        );

        var activities = managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        assertThat(activities.getFirst().reminderDot())
                .isTrue();
    }

    @Test
    void verifiedOrganizationReceivesCreatorReminder()
            throws Exception {

        Account organization = createOrganization(
                OrganizationVerificationState.VERIFIED
        );

        createActivity(
                organization,
                "Actividad organizacional",
                BASE.plus(12, ChronoUnit.HOURS)
        );

        mockMvc.perform(
                        get(MANAGEMENT_URL)
                                .with(user(organization.getEmailNormalized())
                                        .roles("ORGANIZATION"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].reminderDot")
                        .value(true));
    }

    @Test
    void revokedOrganizationCannotAccessManagementPanel()
            throws Exception {

        Account organization = createOrganization(
                OrganizationVerificationState.REVOKED
        );

        mockMvc.perform(
                get(MANAGEMENT_URL)
                        .with(user(organization.getEmailNormalized())
                                .roles("ORGANIZATION"))
        ).andExpect(status().isForbidden());

        mockMvc.perform(
                get(MANAGEMENT_PAGE)
                        .with(user(organization.getEmailNormalized())
                                .roles("ORGANIZATION"))
        ).andExpect(status().isForbidden());
    }

    @Test
    void administratorCannotAccessCreatorPanel()
            throws Exception {

        Account admin = accountRepository.saveAndFlush(
                Account.initialAdmin(
                        randomEmail(),
                        "hash",
                        now()
                )
        );

        mockMvc.perform(
                get(MANAGEMENT_PAGE)
                        .with(user(admin.getEmailNormalized())
                                .roles("ADMIN"))
        ).andExpect(status().isForbidden());
    }

    @Test
    void anonymousUserCannotAccessCreatorPanel()
            throws Exception {

        mockMvc.perform(get(MANAGEMENT_PAGE))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(get(MANAGEMENT_URL))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void creatorOnlySeesOwnActivities()
            throws Exception {

        createActivity(
                creator,
                "Actividad propia",
                BASE.plus(12, ChronoUnit.HOURS)
        );

        createActivity(
                outsider,
                "Actividad externa",
                BASE.plus(10, ChronoUnit.HOURS)
        );

        mockMvc.perform(
                        get(MANAGEMENT_URL)
                                .with(user(creator.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].title")
                        .value("Actividad propia"))
                .andExpect(content().string(
                        not(containsString("Actividad externa"))
                ));
    }

    @Test
    void participantReminderStartsExactlyTwoHoursBeforeActivity() {

        Activity activity = createActivity(
                creator,
                "Actividad inscrita",
                BASE.plus(4, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        clock.setInstant(
                BASE.plus(2, ChronoUnit.HOURS)
                        .minusSeconds(1)
        );

        var before = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(before.upcomingActivities()
                .getFirst().reminderDot()).isFalse();

        clock.setInstant(
                BASE.plus(2, ChronoUnit.HOURS)
        );

        var inside = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(inside.upcomingActivities()
                .getFirst().reminderDot()).isTrue();
    }

    @Test
    void participantReminderIsDisabledByDefault()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Actividad sin recordatorio",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.upcomingActivities[0].reminderDot"
                ).value(false));

        mockMvc.perform(
                        get(ENROLLMENTS_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].needsSoonIndicator")
                        .value(false))
                .andExpect(jsonPath("$[0].reminderUnread")
                        .value(false));

        mockMvc.perform(
                        get(REMINDERS_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount")
                        .value(0));
    }

    @Test
    void enablingRemindersUpdatesPlanAndEnrollments()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Actividad con recordatorio",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.upcomingActivities[0].reminderDot"
                ).value(true));

        mockMvc.perform(
                        get(ENROLLMENTS_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].needsSoonIndicator")
                        .value(true))
                .andExpect(jsonPath("$[0].reminderUnread")
                        .value(true));

        mockMvc.perform(
                        get(REMINDERS_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount")
                        .value(1));
    }

    @Test
    void disablingRemindersImmediatelyRemovesIndicators()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Actividad configurable",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        preferenceService.updateEventReminder(
                person.getEmailNormalized(),
                false
        );

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.upcomingActivities[0].reminderDot"
                ).value(false));

        mockMvc.perform(
                        get(REMINDERS_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount")
                        .value(0));
    }

    @Test
    void viewedReminderKeepsVisualIndicatorUntilActivityStarts()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Recordatorio visualizado",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        mockMvc.perform(
                        post(REMINDERS_URL + "/vistos")
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                                .with(csrf())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedCount")
                        .value(1));

        mockMvc.perform(
                        get(ENROLLMENTS_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].needsSoonIndicator")
                        .value(true))
                .andExpect(jsonPath("$[0].reminderUnread")
                        .value(false));

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.upcomingActivities[0].reminderDot"
                ).value(true));

        clock.setInstant(
                BASE.plus(1, ChronoUnit.HOURS)
        );

        mockMvc.perform(
                        get(PLAN_URL)
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upcomingActivities")
                        .isEmpty());
    }

    @Test
    void disabledRemindersCannotBeMarkedAsViewed()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Recordatorio desactivado",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        ActivityEnrollment enrollment = enroll(
                person,
                activity
        );

        mockMvc.perform(
                        post(REMINDERS_URL + "/vistos")
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                                .with(csrf())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedCount")
                        .value(0));

        ActivityEnrollment saved = enrollmentRepository
                .findById(enrollment.getId())
                .orElseThrow();

        assertThat(saved.getReminderViewedAt()).isNull();
    }

    @Test
    void cancelledEnrollmentRemovesParticipantReminder()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Inscripción cancelada",
                BASE.plus(2, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        mockMvc.perform(
                        post(ENROLLMENTS_URL + "/"
                                + activity.getId() + "/cancelacion")
                                .with(user(person.getEmailNormalized())
                                        .roles("PERSON"))
                                .with(csrf())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.needsSoonIndicator")
                        .value(false))
                .andExpect(jsonPath("$.reminderUnread")
                        .value(false));

        var plan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(plan.upcomingActivities()).isEmpty();
    }

    @Test
    void creatorAndParticipantHaveDifferentReminderWindows() {

        Activity activity = createActivity(
                creator,
                "Ventanas independientes",
                BASE.plus(12, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        var creatorActivities = managementService
                .getOwnActivities(
                        creator.getEmailNormalized()
                );

        var personalPlan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(creatorActivities.getFirst()
                .reminderDot()).isTrue();

        assertThat(personalPlan.upcomingActivities()
                .getFirst().reminderDot()).isFalse();

        clock.setInstant(
                BASE.plus(10, ChronoUnit.HOURS)
        );

        var updatedPlan = planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        assertThat(updatedPlan.upcomingActivities()
                .getFirst().reminderDot()).isTrue();
    }

    @Test
    void creatorPanelDisplaysRedDotForUpcomingActivity()
            throws Exception {

        createActivity(
                creator,
                "Taller comunitario",
                BASE.plus(10, ChronoUnit.HOURS)
        );

        mockMvc.perform(
                        get(MANAGEMENT_PAGE)
                                .with(user(creator.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(view().name("activity/management"))
                .andExpect(model().attribute("reminderCount", 1L))
                .andExpect(content().string(
                        containsString("Taller comunitario")
                ))
                .andExpect(content().string(
                        containsString("creator-reminder-dot")
                ))
                .andExpect(content().string(
                        containsString("name=\"_csrf\"")
                ));
    }

    @Test
    void creatorPanelHidesRedDotOutsideReminderWindow()
            throws Exception {

        createActivity(
                creator,
                "Actividad futura",
                BASE.plus(48, ChronoUnit.HOURS)
        );

        mockMvc.perform(
                        get(MANAGEMENT_PAGE)
                                .with(user(creator.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(model().attribute("reminderCount", 0L))
                .andExpect(content().string(
                        not(containsString("creator-reminder-dot"))
                ));
    }

    @Test
    void creatorPanelHidesReminderForCancelledActivity()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Actividad cancelada",
                BASE.plus(24, ChronoUnit.HOURS)
        );

        managementService.cancelOwnActivity(
                creator.getEmailNormalized(),
                activity.getId()
        );

        mockMvc.perform(
                        get(MANAGEMENT_PAGE)
                                .with(user(creator.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(model().attribute("reminderCount", 0L))
                .andExpect(content().string(
                        containsString("Cancelada")
                ))
                .andExpect(content().string(
                        not(containsString("creator-reminder-dot"))
                ));
    }

    @Test
    void verifiedOrganizationCanOpenManagementPage()
            throws Exception {

        Account organization = createOrganization(
                OrganizationVerificationState.VERIFIED
        );

        createActivity(
                organization,
                "Encuentro organizacional",
                BASE.plus(12, ChronoUnit.HOURS)
        );

        mockMvc.perform(
                        get(MANAGEMENT_PAGE)
                                .with(user(organization.getEmailNormalized())
                                        .roles("ORGANIZATION"))
                )
                .andExpect(status().isOk())
                .andExpect(view().name("activity/management"))
                .andExpect(content().string(
                        containsString("Encuentro organizacional")
                ))
                .andExpect(content().string(
                        containsString("creator-reminder-dot")
                ));
    }

    @Test
    void accountPageIncludesManagementAccess()
            throws Exception {

        mockMvc.perform(
                        get("/cuenta/acceso")
                                .with(user(creator.getEmailNormalized())
                                        .roles("PERSON"))
                )
                .andExpect(status().isOk())
                .andExpect(model().attribute(
                        "canManageActivities",
                        true
                ))
                .andExpect(content().string(
                        containsString("/mis-actividades")
                ))
                .andExpect(content().string(
                        containsString("/mi-plan")
                ));
    }

    @Test
    void reminderQueriesDoNotSendEmails() {

        Activity activity = createActivity(
                creator,
                "Recordatorio interno",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        planService.getPersonalPlan(
                person.getEmailNormalized()
        );

        managementService.getOwnActivities(
                creator.getEmailNormalized()
        );

        verifyNoInteractions(mailSender);
    }

    @Test
    void repeatedQueriesDoNotDuplicateReminderIndicators()
            throws Exception {

        Activity activity = createActivity(
                creator,
                "Recordatorio único",
                BASE.plus(1, ChronoUnit.HOURS)
        );

        enroll(person, activity);

        enableReminders(person);

        for (int i = 0; i < 3; i++) {

            mockMvc.perform(
                            get(REMINDERS_URL)
                                    .with(user(person.getEmailNormalized())
                                            .roles("PERSON"))
                    )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.pendingCount")
                            .value(1));

            mockMvc.perform(
                            get(MANAGEMENT_PAGE)
                                    .with(user(creator.getEmailNormalized())
                                            .roles("PERSON"))
                    )
                    .andExpect(status().isOk())
                    .andExpect(model().attribute(
                            "reminderCount",
                            1L
                    ));
        }
    }

    private Account createPerson(String name) {

        OffsetDateTime createdAt = now().minusDays(30);

        Account account = Account.pendingPerson(
                randomEmail(),
                "hash",
                createdAt
        );

        account.attachPersonProfile(
                new PersonProfile(
                        name,
                        1980,
                        "Participar en actividades",
                        "Temuco",
                        Set.of("Lectura"),
                        TextSize.STANDARD,
                        null
                )
        );

        account.applyAdminDecision(
                ReviewDecision.APPROVE,
                createdAt
        );

        account.markEmailVerified(createdAt);

        return accountRepository.saveAndFlush(account);
    }

    private Account createOrganization(
            OrganizationVerificationState verificationState
    ) {

        String email = randomEmail();

        Account organization = Account.pendingOrganization(
                email,
                "hash",
                now()
        );

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE
        );

        organization = accountRepository.saveAndFlush(
                organization
        );

        organizationRepository.saveAndFlush(
                new OrganizationProfile(
                        organization.getId(),
                        "Organización de prueba",
                        UUID.randomUUID().toString()
                                .substring(0, 8) + "-5",
                        email,
                        "Comunitaria",
                        "Responsable privado",
                        verificationState
                )
        );

        return organization;
    }

    private Activity createActivity(
            Account owner,
            String title,
            Instant startsAt
    ) {

        OffsetDateTime start = OffsetDateTime.ofInstant(
                startsAt,
                ZoneOffset.UTC
        );

        return activityRepository.saveAndFlush(
                new Activity(
                        owner,
                        title,
                        "Socialización",
                        "Actividad de prueba RF21",
                        start,
                        60,
                        20,
                        "Centro comunitario",
                        Set.of(),
                        now().minusDays(3),
                        "Temuco",
                        null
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

    private void enableReminders(Account account) {

        preferenceService.updateEventReminder(
                account.getEmailNormalized(),
                true
        );
    }

    private String randomEmail() {

        return UUID.randomUUID() + "@ejemplo.cl";
    }

    private OffsetDateTime now() {

        return OffsetDateTime.ofInstant(
                clock.instant(),
                ZoneOffset.UTC
        );
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        MutableClock activityReminderTestClock() {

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