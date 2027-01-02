package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.SavedActivity;
import cl.entrenos.activity.domain.SavedActivityId;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.SavedActivityRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:entrenos-saved-activity-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SavedActivityTest {

    @Autowired private AccountRepository accountRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private SavedActivityRepository savedActivityRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MockMvc mockMvc;

    @BeforeEach
    @AfterEach
    void clearTestData() {
        jdbcTemplate.update("delete from saved_activity");
        jdbcTemplate.update("delete from activity_accessibility_option");
        jdbcTemplate.update("delete from activity");
        jdbcTemplate.update("delete from organization_profile");
        jdbcTemplate.update("delete from account_token");
        jdbcTemplate.update("delete from account_session");
        jdbcTemplate.update("delete from admin_account_review");
        jdbcTemplate.update("delete from person_profile_interest");
        jdbcTemplate.update("delete from person_profile");
        jdbcTemplate.update("delete from auth_rate_limit");
        jdbcTemplate.update("delete from account");
    }

    @Test
    void flywayAppliesV1ThroughV21AndCreatesCompositeKeyForeignKeysAndActivityIndex() {
        List<String> appliedVersions = jdbcTemplate.queryForList("""
                select version
                from flyway_schema_history
                where success = true and version is not null
                order by installed_rank
                """, String.class);

        assertThat(appliedVersions).containsExactly(
                "1", "2", "3", "4", "5", "6", "7", "8",
                "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.table_constraints
                where lower(table_name) = 'saved_activity' and constraint_type = 'PRIMARY KEY'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.table_constraints
                where lower(table_name) = 'saved_activity' and constraint_type = 'FOREIGN KEY'
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.indexes
                where lower(index_name) = 'ix_saved_activity_activity_id'
                """, Integer.class)).isEqualTo(1);
    }

    @Test
    void activeVerifiedApprovedPersonCanSaveRepeatedlyUsingSessionIdentityWithoutChangingActivity() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl");
        Account otherPerson = saveActivePerson("otra-persona@ejemplo.cl");
        Activity activity = saveActivity(person);

        mockMvc.perform(post(saveUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .param("personAccountId", otherPerson.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/actividades/guardadas"));
        mockMvc.perform(post(saveUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .param("personAccountId", otherPerson.getId().toString()))
                .andExpect(status().is3xxRedirection());

        assertThat(savedActivityRepository.count()).isEqualTo(1);
        assertThat(savedActivityRepository.findAllForPerson(person.getId()))
                .singleElement()
                .satisfies(saved -> {
                    assertThat(saved.getPerson().getId()).isEqualTo(person.getId());
                    assertThat(saved.getActivity().getId()).isEqualTo(activity.getId());
                });
        assertThat(activityRepository.findById(activity.getId())).get()
                .satisfies(saved -> {
                    assertThat(saved.getCapacity()).isEqualTo(8);
                    assertThat(saved.getStatus()).isEqualTo(ActivityStatus.PUBLISHED);
                });
    }

    @Test
    void savedActivitiesAreVisibleOnlyToTheSessionPersonAndTheViewRendersCsrf() throws Exception {
        Account owner = saveActivePerson("duena@ejemplo.cl");
        Account otherPerson = saveActivePerson("otra-persona@ejemplo.cl");
        Activity activity = saveActivity(owner);
        savedActivityRepository.saveAndFlush(new SavedActivity(owner, activity));

        mockMvc.perform(get("/actividades/guardadas").with(user(otherPerson.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(view().name("activity/saved"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Aún no tienes actividades guardadas")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(activity.getTitle()))));

        mockMvc.perform(get("/actividades/guardadas").with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Quitar de guardadas")));
    }

    @Test
    void eligiblePersonCanSaveAndRemoveFromThePublicDetailWithCsrfForms() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl");
        Activity activity = saveActivity(person);

        mockMvc.perform(get(detailUrl(activity)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Guardar actividad"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Quitar de guardadas"))));

        mockMvc.perform(get(detailUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Guardar actividad")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(saveUrl(activity))));

        mockMvc.perform(post(saveUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/actividades/guardadas"));
        assertThat(savedActivityRepository.count()).isEqualTo(1);
        assertThat(activityRepository.findById(activity.getId())).get()
                .satisfies(saved -> {
                    assertThat(saved.getCapacity()).isEqualTo(8);
                    assertThat(saved.getStatus()).isEqualTo(ActivityStatus.PUBLISHED);
                });

        mockMvc.perform(get(detailUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Quitar de guardadas")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(removeUrl(activity))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Guardar actividad"))));

        mockMvc.perform(post(removeUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(savedActivityRepository.count()).isZero();
    }

    @Test
    void savedActivityDatesArePresentedInSantiagoAcrossUtcDateBoundary() throws Exception {
        Account person = saveActivePerson("persona-fecha@ejemplo.cl");
        OffsetDateTime storedUtc = OffsetDateTime.of(2025, 7, 2, 2, 30, 0, 0, ZoneOffset.UTC);
        Activity activity = activityRepository.saveAndFlush(new Activity(person, "Actividad con cambio de fecha",
                "Socialización", null, storedUtc, 60, 8, "Centro comunitario", Set.of(), OffsetDateTime.now()));
        savedActivityRepository.saveAndFlush(new SavedActivity(person, activity));
        OffsetDateTime expectedLocal = storedUtc.atZoneSameInstant(ZoneId.of("America/Santiago")).toOffsetDateTime();
        String expectedText = expectedLocal.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));

        assertThat(expectedLocal.toLocalDate()).isNotEqualTo(storedUtc.toLocalDate());
        mockMvc.perform(get("/actividades/guardadas").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(expectedText)));
    }

    @Test
    void signedInPersonCanReachSavedActivitiesFromTheAccountLandingPage() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl");

        mockMvc.perform(get("/cuenta/acceso").with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/actividades/guardadas")));
    }

    @Test
    void removalIsIdempotentScopedToOwnerAndLeavesActivityUnchanged() throws Exception {
        Account owner = saveActivePerson("duena@ejemplo.cl");
        Account otherPerson = saveActivePerson("otra-persona@ejemplo.cl");
        Activity activity = saveActivity(owner);
        savedActivityRepository.saveAndFlush(new SavedActivity(owner, activity));

        mockMvc.perform(post(removeUrl(activity)).with(user(otherPerson.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(savedActivityRepository.count()).isEqualTo(1);

        mockMvc.perform(post(removeUrl(activity)).with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(post(removeUrl(activity)).with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().is3xxRedirection());

        assertThat(savedActivityRepository.count()).isZero();
        assertThat(activityRepository.findById(activity.getId())).get()
                .satisfies(saved -> {
                    assertThat(saved.getCapacity()).isEqualTo(8);
                    assertThat(saved.getStatus()).isEqualTo(ActivityStatus.PUBLISHED);
                });
    }

    @Test
    void cancelledSavedActivityStaysStoredIsHiddenFromListAndCanStillBeRemoved() throws Exception {
        Account owner = saveActivePerson("duena-actividad-cancelada@ejemplo.cl");
        Activity published = saveActivity(owner, "Actividad publicada guardada");
        Activity cancelled = saveActivity(owner, "Actividad cancelada guardada");
        assertThat(cancelled.cancelForOrganizationRevocation(OffsetDateTime.now())).isTrue();
        activityRepository.saveAndFlush(cancelled);
        savedActivityRepository.saveAndFlush(new SavedActivity(owner, published));
        savedActivityRepository.saveAndFlush(new SavedActivity(owner, cancelled));

        assertThat(savedActivityRepository.count()).isEqualTo(2);
        assertThat(savedActivityRepository.findById(new SavedActivityId(owner.getId(), cancelled.getId()))).isPresent();
        assertThat(savedActivityRepository.findAllForPerson(owner.getId()))
                .extracting(saved -> saved.getActivity().getId())
                .containsExactly(published.getId());
        mockMvc.perform(get("/actividades/guardadas").with(user(owner.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(published.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(cancelled.getTitle()))));

        mockMvc.perform(post(removeUrl(cancelled)).with(user(owner.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(savedActivityRepository.findById(new SavedActivityId(owner.getId(), cancelled.getId()))).isEmpty();
        assertThat(savedActivityRepository.count()).isEqualTo(1);
    }

    @Test
    void organizationsAndAdministratorsCannotReadOrChangeSavedActivities() throws Exception {
        Account organization = Account.pendingOrganization("org@ejemplo.cl", passwordEncoder.encode("clave-segura-prueba"),
                OffsetDateTime.now());
        organization.applyOrganizationDecision(ReviewDecision.APPROVE);
        accountRepository.saveAndFlush(organization);
        Account admin = accountRepository.saveAndFlush(Account.initialAdmin("admin@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now()));
        Activity activity = saveActivity(organization);

        assertForbiddenFor("org@ejemplo.cl", "ORGANIZATION", activity);
        assertForbiddenFor(admin.getEmailNormalized(), "ADMIN", activity);
        assertThat(savedActivityRepository.count()).isZero();
    }

    @Test
    void pendingOrUnverifiedPersonsCannotReadOrChangeSavedActivities() throws Exception {
        Account approvedButUnverified = Account.pendingPerson("aprobada-no-verificada@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now());
        approvedButUnverified.applyAdminDecision(ReviewDecision.APPROVE, OffsetDateTime.now());
        accountRepository.saveAndFlush(approvedButUnverified);
        Account verifiedButNotApproved = Account.pendingPerson("verificada-no-aprobada@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now());
        verifiedButNotApproved.markEmailVerified(OffsetDateTime.now());
        accountRepository.saveAndFlush(verifiedButNotApproved);
        UUID activityId = UUID.randomUUID();
        Activity activity = saveActivity(approvedButUnverified);

        for (String email : List.of(approvedButUnverified.getEmailNormalized(), verifiedButNotApproved.getEmailNormalized())) {
            mockMvc.perform(get(detailUrl(activity))
                            .with(user(email).roles("PERSON")))
                    .andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.not(
                            org.hamcrest.Matchers.containsString("Guardar actividad"))));
            mockMvc.perform(get("/actividades/guardadas").with(user(email).roles("PERSON")))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/actividades/" + activityId + "/guardar")
                            .with(user(email).roles("PERSON")).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        assertThat(savedActivityRepository.count()).isZero();
    }

    @Test
    void savingCancelledOrCompletedActivityReturnsNotFound() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl");
        for (ActivityStatus status : List.of(ActivityStatus.CANCELLED, ActivityStatus.COMPLETED)) {
            Activity activity = saveActivity(person);
            jdbcTemplate.update("update activity set status = ? where id = ?", status.name(), activity.getId());

            mockMvc.perform(post(saveUrl(activity))
                            .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                    .andExpect(status().isNotFound());
        }
        assertThat(savedActivityRepository.count()).isZero();
    }

    @Test
    void missingActivityIsNotFoundForSaveAndRemoval() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl");
        UUID missingActivityId = UUID.randomUUID();

        mockMvc.perform(post("/actividades/" + missingActivityId + "/guardar")
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/actividades/" + missingActivityId + "/quitar-guardado")
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(savedActivityRepository.count()).isZero();
    }

    @Test
    void saveAndRemovalRequireCsrfTokens() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl");
        Activity activity = saveActivity(person);

        mockMvc.perform(post(saveUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(removeUrl(activity)).with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        assertThat(savedActivityRepository.count()).isZero();
    }

    @Test
    void databaseRejectsDuplicatePairsAndUnknownForeignKeys() {
        Account person = saveActivePerson("persona@ejemplo.cl");
        Activity activity = saveActivity(person);
        savedActivityRepository.saveAndFlush(new SavedActivity(person, activity));

        assertThatThrownBy(() -> jdbcTemplate.update("""
                insert into saved_activity (person_account_id, activity_id) values (?, ?)
                """, person.getId(), activity.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("""
                insert into saved_activity (person_account_id, activity_id) values (?, ?)
                """, UUID.randomUUID(), activity.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("""
                insert into saved_activity (person_account_id, activity_id) values (?, ?)
                """, person.getId(), UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(savedActivityRepository.count()).isEqualTo(1);
    }

    private void assertForbiddenFor(String email, String role, Activity activity) throws Exception {
        mockMvc.perform(get(detailUrl(activity)).with(user(email).roles(role)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Guardar actividad"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Quitar de guardadas"))));
        mockMvc.perform(get("/actividades/guardadas").with(user(email).roles(role)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(saveUrl(activity)).with(user(email).roles(role)).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(removeUrl(activity)).with(user(email).roles(role)).with(csrf()))
                .andExpect(status().isForbidden());
    }

    private Account saveActivePerson(String email) {
        OffsetDateTime now = OffsetDateTime.now();
        Account account = Account.pendingPerson(email, passwordEncoder.encode("clave-segura-prueba"), now);
        account.applyAdminDecision(ReviewDecision.APPROVE, now);
        account.markEmailVerified(now);
        return accountRepository.saveAndFlush(account);
    }

    private Activity saveActivity(Account creator) {
        return saveActivity(creator, "Actividad guardada de prueba");
    }

    private Activity saveActivity(Account creator, String title) {
        return activityRepository.saveAndFlush(new Activity(creator, title, "Socialización",
                null, OffsetDateTime.now().plusDays(2), 60, 8, "Centro comunitario", Set.of(), OffsetDateTime.now()));
    }

    private static String saveUrl(Activity activity) {
        return "/actividades/" + activity.getId() + "/guardar";
    }

    private static String detailUrl(Activity activity) {
        return "/actividades/" + activity.getId();
    }

    private static String removeUrl(Activity activity) {
        return "/actividades/" + activity.getId() + "/quitar-guardado";
    }
}
