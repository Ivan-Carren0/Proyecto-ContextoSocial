package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.LocationCoordinates;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCoordinates;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationPostRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.persistence.SavedActivityRepository;
import cl.entrenos.activity.persistence.ActivityCancellationNoticeRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:rf17-participant-privacy-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
class ActivityParticipantPrivacyTest {

    private static final String PRIVACY_ENDPOINT = "/api/mi/privacidad-actividad";
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-30T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private AccountRepository accountRepository;
    @Autowired private OrganizationProfileRepository organizationProfileRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private ActivityEnrollmentRepository enrollmentRepository;
    @Autowired private OrganizationPostRepository organizationPostRepository;
    @Autowired private ActivityCancellationNoticeRepository noticeRepository;
    @Autowired private SavedActivityRepository savedActivityRepository;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private JdbcTemplate jdbcTemplate;

    @MockitoBean private JavaMailSender mailSender;

    @BeforeEach
    void clearData() {
        noticeRepository.deleteAll();
        savedActivityRepository.deleteAll();
        organizationPostRepository.deleteAll();
        enrollmentRepository.deleteAll();
        activityRepository.deleteAll();
        organizationProfileRepository.deleteAll();
        accountRepository.deleteAll();
    }

    @Test
    void privacyDefaultsToHiddenAndTwoPreferencesPersistIndependentlyWithCsrf() throws Exception {
        Account person = savePerson("privacidad@ejemplo.cl", "Persona visible", Set.of("Caminatas"), "apoyo privado");

        mockMvc.perform(get(PRIVACY_ENDPOINT).with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showPhotoInActivity").value(false))
                .andExpect(jsonPath("$.showInterestsInActivity").value(false));

        mockMvc.perform(put(PRIVACY_ENDPOINT)
                        .with(user(person.getEmailNormalized()).roles("PERSON"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showPhotoInActivity\":true,\"showInterestsInActivity\":false}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put(PRIVACY_ENDPOINT)
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showPhotoInActivity\":true,\"showInterestsInActivity\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showPhotoInActivity").value(true))
                .andExpect(jsonPath("$.showInterestsInActivity").value(false));

        mockMvc.perform(put(PRIVACY_ENDPOINT)
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showPhotoInActivity\":false,\"showInterestsInActivity\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showPhotoInActivity").value(false))
                .andExpect(jsonPath("$.showInterestsInActivity").value(true));

        mockMvc.perform(get(PRIVACY_ENDPOINT).with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showPhotoInActivity").value(false))
                .andExpect(jsonPath("$.showInterestsInActivity").value(true));

        mockMvc.perform(put(PRIVACY_ENDPOINT)
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showPhotoInActivity\":true}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void suppliedAccountIdCannotChangeAnotherPersonsPrivacyPreferences() throws Exception {
        Account authenticatedPerson = savePerson("dueña-preferencias@ejemplo.cl", "Dueña", Set.of(), null);
        Account otherPerson = savePerson("otra-preferencias@ejemplo.cl", "Otra persona", Set.of(), null);

        mockMvc.perform(put(PRIVACY_ENDPOINT)
                        .with(user(authenticatedPerson.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + otherPerson.getId()
                                + "\",\"showPhotoInActivity\":true,\"showInterestsInActivity\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.showPhotoInActivity").value(true))
                .andExpect(jsonPath("$.showInterestsInActivity").value(true));

        PersonProfile persistedOtherProfile = accountRepository.findById(otherPerson.getId())
                .orElseThrow().getPersonProfile();
        assertThat(persistedOtherProfile.isShowPhotoInActivity()).isFalse();
        assertThat(persistedOtherProfile.isShowInterestsInActivity()).isFalse();
    }

    @Test
    void flywayAppliesV14AndCreatesBothPrivacyColumns() {
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from flyway_schema_history
                where success = true and version = '14'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.columns
                where lower(table_name) = 'person_profile'
                  and lower(column_name) in ('show_photo_in_activity', 'show_interests_in_activity')
                """, Integer.class)).isEqualTo(2);
    }

    @Test
    void organizationAdminAndAnonymousCannotManagePersonalPrivacyPreferences() throws Exception {
        Account organization = saveOrganization("org-privacidad@ejemplo.cl");
        Account pendingPerson = accountRepository.saveAndFlush(Account.pendingPerson(
                "pendiente-privacidad@ejemplo.cl", "hash", NOW));
        Account admin = Account.initialAdmin("admin-privacidad@ejemplo.cl", "hash", NOW);
        accountRepository.saveAndFlush(admin);

        mockMvc.perform(get(PRIVACY_ENDPOINT))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put(PRIVACY_ENDPOINT)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showPhotoInActivity\":true,\"showInterestsInActivity\":true}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(PRIVACY_ENDPOINT).with(user(organization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(PRIVACY_ENDPOINT).with(user(admin.getEmailNormalized()).roles("ADMIN")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(PRIVACY_ENDPOINT).with(user(pendingPerson.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
    }

    @Test
    void organizerAndConfirmedParticipantCanReadNamesButHiddenInterestsAndPrivateDataStayOut() throws Exception {
        Account organization = saveOrganization("org-roster@ejemplo.cl");
        Account participant = savePerson("participante-roster@ejemplo.cl", "Nombre que siempre aparece",
                Set.of("Caminatas", "Cultura"), "apoyo confidencial");
        Activity activity = saveActivity(organization);
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(participant, activity, NOW));

        mockMvc.perform(get("/api/mi/actividades/" + activity.getId() + "/participantes")
                        .with(user(organization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].displayName").value("Nombre que siempre aparece"))
                .andExpect(jsonPath("$[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$[0].showPhotoInActivity").value(false))
                .andExpect(jsonPath("$[0].interests").doesNotExist());

        mockMvc.perform(get("/api/actividades/" + activity.getId() + "/participantes")
                        .with(user(participant.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].displayName").value("Nombre que siempre aparece"))
                .andExpect(jsonPath("$[0].showPhotoInActivity").value(false))
                .andExpect(jsonPath("$[0].interests").doesNotExist())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("participante-roster@ejemplo.cl"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("apoyo confidencial"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-33.4484"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-70.6693"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7359"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-72.5904"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("photoUrl"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("imageUrl"))));
    }

    @Test
    void visibleInterestsAppearOnlyWhenEnabledAndPublicProfileVisibilityIsUnchanged() throws Exception {
        Account organizer = savePerson("organizador-persona@ejemplo.cl", "Organizadora", Set.of(), null);
        Account participant = savePerson("participante-visible@ejemplo.cl", "Nombre participante",
                Set.of("Caminatas", "Cultura"), null);
        Activity activity = saveActivity(organizer);
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(participant, activity, NOW));

        mockMvc.perform(put(PRIVACY_ENDPOINT)
                        .with(user(participant.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showPhotoInActivity\":true,\"showInterestsInActivity\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/actividades/" + activity.getId() + "/participantes")
                        .with(user(organizer.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].displayName").value("Nombre participante"))
                .andExpect(jsonPath("$[0].showPhotoInActivity").value(true))
                .andExpect(jsonPath("$[0].interests").isArray())
                .andExpect(jsonPath("$[0].interests.length()").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("photoUrl"))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("imageUrl"))));

        mockMvc.perform(get("/personas/" + participant.getId() + "/perfil"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("Caminatas")));
    }

    @Test
    void nonParticipantCannotReadRosterAndCancelledEnrollmentDoesNotGrantAccess() throws Exception {
        Account organizer = savePerson("dueña-roster@ejemplo.cl", "Dueña", Set.of(), null);
        Account participant = savePerson("inscrita-roster@ejemplo.cl", "Inscrita", Set.of(), null);
        Account stranger = savePerson("ajena-roster@ejemplo.cl", "Ajena", Set.of(), null);
        Activity activity = saveActivity(organizer);
        ActivityEnrollment enrollment = enrollmentRepository.saveAndFlush(new ActivityEnrollment(participant, activity, NOW));
        String rosterUrl = "/api/actividades/" + activity.getId() + "/participantes";

        mockMvc.perform(get(rosterUrl))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get(rosterUrl)
                        .with(user(stranger.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());

        enrollment.markCancelled(NOW.plusMinutes(1));
        enrollmentRepository.saveAndFlush(enrollment);
        mockMvc.perform(get(rosterUrl)
                        .with(user(participant.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rosterQueryCountDoesNotGrowWithParticipantCount() throws Exception {
        Account organizer = savePerson("nplusone-organizer@ejemplo.cl", "Organizador", Set.of(), null);
        Activity activity = saveActivity(organizer);
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(
                savePerson("nplusone-one@ejemplo.cl", "Persona uno", Set.of("Cultura"), null), activity, NOW));

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        String url = "/api/actividades/" + activity.getId() + "/participantes";
        mockMvc.perform(get(url).with(user(organizer.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk());
        long oneParticipantQueries = statistics.getPrepareStatementCount();

        for (int index = 2; index <= 8; index++) {
            Account participant = savePerson("nplusone-" + index + "@ejemplo.cl", "Persona " + index,
                    Set.of("Cultura", "Deporte"), null);
            enrollmentRepository.saveAndFlush(new ActivityEnrollment(participant, activity, NOW));
        }

        statistics.clear();
        mockMvc.perform(get(url).with(user(organizer.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk());
        long eightParticipantQueries = statistics.getPrepareStatementCount();

        assertThat(eightParticipantQueries).isEqualTo(oneParticipantQueries);
    }

    private Account savePerson(String email, String displayName, Set<String> interests, String supportNeeds) {
        Account account = Account.pendingPerson(email, "hash", NOW);
        account.applyAdminDecision(ReviewDecision.APPROVE, NOW);
        account.markEmailVerified(NOW);
        PersonProfile profile = new PersonProfile(displayName, 1950, null, "Temuco", interests,
                TextSize.STANDARD, supportNeeds);
        if (email.equals("participante-roster@ejemplo.cl")) {
            profile.updateLocationPreference(true,
                    new LocationCoordinates(new BigDecimal("-33.4484"), new BigDecimal("-70.6693")));
        }
        account.attachPersonProfile(profile);
        return accountRepository.saveAndFlush(account);
    }

    private Account saveOrganization(String email) {
        Account account = Account.pendingOrganization(email, "hash", NOW);
        account.applyOrganizationDecision(ReviewDecision.APPROVE);
        accountRepository.saveAndFlush(account);
        organizationProfileRepository.saveAndFlush(new OrganizationProfile(account.getId(), "Organización pública",
                UUID.randomUUID().toString().substring(0, 8) + "-5", email, "Comunitaria",
                "Responsable privado", OrganizationVerificationState.VERIFIED));
        return account;
    }

    private Activity saveActivity(Account creator) {
        return activityRepository.saveAndFlush(new Activity(creator, "Actividad de privacidad", "Socialización",
                "Descripción", NOW.plusDays(2), 60, 20, "Centro", Set.of(), NOW,
                "Temuco", new ActivityCoordinates(new BigDecimal("-38.7359"), new BigDecimal("-72.5904"))));
    }
}
