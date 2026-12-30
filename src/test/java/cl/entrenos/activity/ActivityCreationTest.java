package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.ActivityCreationService;
import cl.entrenos.activity.service.CreateActivityCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:entrenos-activity-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ActivityCreationTest {

    private static final ZoneId SANTIAGO = ZoneId.of("America/Santiago");

    @Autowired private AccountRepository accountRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private OrganizationProfileRepository organizationProfileRepository;
    @Autowired private ActivityCreationService activityCreationService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MockMvc mockMvc;

    @BeforeEach
    void clearActivityData() {
        clearDatabase();
    }

    @AfterEach
    void removeActivityData() {
        clearDatabase();
    }

    private void clearDatabase() {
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
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void activeVerifiedPersonCanOpenTheCreationForm() throws Exception {
        saveActivePerson("persona@ejemplo.cl");

        mockMvc.perform(get("/actividades/crear"))
                .andExpect(status().isOk())
                .andExpect(view().name("activity/create"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Crear una actividad")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Socialización")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Duración (minutos)")));
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void signedInLandingPageLinksToActivityCreation() throws Exception {
        mockMvc.perform(get("/cuenta/acceso"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/actividades/crear")));
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void validActivityIsPublishedWithConfiguredCapacityAndAccessibilityOptions() throws Exception {
        Account creator = saveActivePerson("persona@ejemplo.cl");
        Account otherPerson = saveActivePerson("otra-persona@ejemplo.cl");
        LocalDate date = LocalDate.now(SANTIAGO).plusDays(2);
        LocalTime time = LocalTime.of(11, 0);

        mockMvc.perform(post("/actividades").with(csrf())
                        .param("title", "  Conversación y café  ")
                        .param("category", "Socialización")
                        .param("date", date.toString())
                        .param("time", time.toString())
                        .param("location", "Cafetería del barrio")
                        .param("durationMinutes", "90")
                        .param("capacity", "12")
                        .param("description", "Un encuentro para conversar.")
                        .param("creatorAccountId", otherPerson.getId().toString())
                        .param("accessibilityOptions", "Acceso universal\nAcompañante"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/actividades/crear"));

        Activity activity = activityRepository.findAll().stream().findFirst().orElseThrow();
        assertThat(activity.getCreator().getId()).isEqualTo(creator.getId());
        assertThat(activity.getCreator().getId()).isNotEqualTo(otherPerson.getId());
        assertThat(activity.getTitle()).isEqualTo("Conversación y café");
        assertThat(activity.getCategory()).isEqualTo("Socialización");
        assertThat(activity.getStatus()).isEqualTo(ActivityStatus.PUBLISHED);
        assertThat(activity.getStartsAt().toInstant())
                .isEqualTo(date.atTime(time).atZone(SANTIAGO).toInstant());
        assertThat(activity.getDurationMinutes()).isEqualTo(90);
        assertThat(activity.getCapacity()).isEqualTo(12);
        assertThat(activity.getLocation()).isEqualTo("Cafetería del barrio");
        assertThat(activity.getDescription()).isEqualTo("Un encuentro para conversar.");
        assertThat(activity.getAccessibilityOptions()).containsExactlyInAnyOrder("Acceso universal", "Acompañante");
        assertThat(activityRepository.count()).isEqualTo(1);
    }

    @Test
    void serviceRejectsPastStartAndNonPositiveDurationOrCapacity() {
        Account creator = saveActivePerson("persona@ejemplo.cl");
        LocalDate tomorrow = LocalDate.now(SANTIAGO).plusDays(1);

        assertThatThrownBy(() -> activityCreationService.create(creator.getEmailNormalized(),
                command(tomorrow.minusDays(2), LocalTime.NOON, 60, 10)))
                .isInstanceOf(cl.entrenos.activity.service.InvalidActivityDataException.class)
                .hasMessageContaining("futuras");
        assertThatThrownBy(() -> activityCreationService.create(creator.getEmailNormalized(),
                command(tomorrow, LocalTime.NOON, 0, 10)))
                .isInstanceOf(cl.entrenos.activity.service.InvalidActivityDataException.class)
                .hasMessageContaining("duración");
        assertThatThrownBy(() -> activityCreationService.create(creator.getEmailNormalized(),
                command(tomorrow, LocalTime.NOON, 60, 0)))
                .isInstanceOf(cl.entrenos.activity.service.InvalidActivityDataException.class)
                .hasMessageContaining("cupos");
        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void formRejectsNonPositiveDurationAndCapacity() throws Exception {
        saveActivePerson("persona@ejemplo.cl");
        LocalDate date = LocalDate.now(SANTIAGO).plusDays(2);

        mockMvc.perform(post("/actividades").with(csrf())
                        .param("title", "Actividad")
                        .param("category", "Socialización")
                        .param("date", date.toString())
                        .param("time", "11:00")
                        .param("location", "Centro comunitario")
                        .param("durationMinutes", "0")
                        .param("capacity", "-1"))
                .andExpect(status().isOk())
                .andExpect(view().name("activity/create"))
                .andExpect(model().attributeHasFieldErrors("form", "durationMinutes", "capacity"));

        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void activityCreationRequiresCsrfToken() throws Exception {
        saveActivePerson("persona@ejemplo.cl");

        mockMvc.perform(post("/actividades")
                        .param("title", "Actividad")
                        .param("category", "Socialización")
                        .param("date", LocalDate.now(SANTIAGO).plusDays(2).toString())
                        .param("time", "11:00")
                        .param("location", "Centro comunitario")
                        .param("durationMinutes", "60")
                        .param("capacity", "10"))
                .andExpect(status().isForbidden());

        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void categoryOutsideConfiguredOptionsIsRejected() throws Exception {
        saveActivePerson("persona@ejemplo.cl");

        mockMvc.perform(post("/actividades").with(csrf())
                        .param("title", "Actividad")
                        .param("category", "Categoría inventada")
                        .param("date", LocalDate.now(SANTIAGO).plusDays(2).toString())
                        .param("time", "11:00")
                        .param("location", "Centro comunitario")
                        .param("durationMinutes", "60")
                        .param("capacity", "10"))
                .andExpect(status().isOk())
                .andExpect(view().name("activity/create"))
                .andExpect(model().attributeHasFieldErrors("form", "category"));

        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void allProductAgreedCategoriesAreAvailableAndAccepted() throws Exception {
        List<String> categories = List.of(
                "Socialización",
                "Actividad física y bienestar",
                "Cultura y aprendizaje",
                "Recreación y tiempo libre",
                "Tecnología y vida digital",
                "Participación comunitaria y voluntariado"
        );
        saveActivePerson("persona@ejemplo.cl");

        assertThat(activityCreationService.getCategoryOptions()).containsExactlyElementsOf(categories);

        LocalDate date = LocalDate.now(SANTIAGO).plusDays(2);
        for (int index = 0; index < categories.size(); index++) {
            mockMvc.perform(post("/actividades").with(csrf())
                            .param("title", "Actividad de categoría " + index)
                            .param("category", categories.get(index))
                            .param("date", date.toString())
                            .param("time", "11:00")
                            .param("location", "Centro comunitario")
                            .param("durationMinutes", "60")
                            .param("capacity", "10"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/actividades/crear"));
        }

        assertThat(activityRepository.findAll())
                .extracting(Activity::getCategory)
                .containsExactlyElementsOf(categories);
    }

    @Test
    @WithMockUser(username = "pendiente@ejemplo.cl", roles = "PERSON")
    void pendingOrUnverifiedPersonCannotOpenTheCreationForm() throws Exception {
        accountRepository.saveAndFlush(Account.pendingPerson("pendiente@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now()));

        mockMvc.perform(get("/actividades/crear")).andExpect(status().isForbidden());
        mockMvc.perform(post("/actividades").with(csrf())
                        .param("capacity", "0"))
                .andExpect(status().isForbidden());
        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "admin@ejemplo.cl", roles = "ADMIN")
    void administratorCannotCreateCommunityActivity() throws Exception {
        Account admin = Account.initialAdmin("admin@ejemplo.cl", passwordEncoder.encode("clave-segura-prueba"),
                OffsetDateTime.now());
        accountRepository.saveAndFlush(admin);

        assertThatThrownBy(() -> activityCreationService.create(admin.getEmailNormalized(),
                command(LocalDate.now(SANTIAGO).plusDays(2), LocalTime.NOON, 60, 10)))
                .isInstanceOf(AccessDeniedException.class);
        mockMvc.perform(post("/actividades").with(csrf())
                        .param("capacity", "0"))
                .andExpect(status().isForbidden());
        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "organizacion@ejemplo.cl", roles = "ORGANIZATION")
    void verifiedOrganizationCanCreateAnActivity() throws Exception {
        Account creator = saveOrganization("organizacion@ejemplo.cl", OrganizationVerificationState.VERIFIED);

        mockMvc.perform(get("/actividades/crear"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")));

        mockMvc.perform(post("/actividades").with(csrf())
                        .param("title", "Taller comunitario")
                        .param("category", "Socialización")
                        .param("date", LocalDate.now(SANTIAGO).plusDays(2).toString())
                        .param("time", "11:00")
                        .param("location", "Sede vecinal")
                        .param("durationMinutes", "75")
                        .param("capacity", "20"))
                .andExpect(status().is3xxRedirection());

        assertThat(activityRepository.findAll()).singleElement()
                .satisfies(activity -> {
                    assertThat(activity.getCreator().getId()).isEqualTo(creator.getId());
                    assertThat(activity.getCapacity()).isEqualTo(20);
                });
    }

    @Test
    @WithMockUser(username = "organizacion@ejemplo.cl", roles = "ORGANIZATION")
    void unverifiedOrganizationCannotOpenTheCreationForm() throws Exception {
        saveOrganization("organizacion@ejemplo.cl", OrganizationVerificationState.PENDING);

        mockMvc.perform(get("/actividades/crear")).andExpect(status().isForbidden());
        mockMvc.perform(post("/actividades").with(csrf())
                        .param("capacity", "0"))
                .andExpect(status().isForbidden());
        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "organizacion@ejemplo.cl", roles = "ORGANIZATION")
    void organizationWithRevokedVerificationCannotOpenOrSubmitTheCreationForm() throws Exception {
        saveOrganization("organizacion@ejemplo.cl", OrganizationVerificationState.REVOKED);

        mockMvc.perform(get("/actividades/crear")).andExpect(status().isForbidden());
        mockMvc.perform(post("/actividades").with(csrf())
                        .param("capacity", "0"))
                .andExpect(status().isForbidden());
        assertThat(activityRepository.count()).isZero();
    }

    @Test
    @WithMockUser(username = "organizacion@ejemplo.cl", roles = "ORGANIZATION")
    void organizationWithoutVerificationProfileCannotCreate() throws Exception {
        saveOrganizationAccount("organizacion@ejemplo.cl");

        mockMvc.perform(get("/actividades/crear")).andExpect(status().isForbidden());
        assertThat(activityRepository.count()).isZero();
    }

    @Test
    void rejectsAnAmbiguousOrNonexistentLocalStartTime() {
        Account creator = saveActivePerson("persona@ejemplo.cl");
        LocalDate dstTransitionDate = LocalDate.of(2027, 9, 5);

        assertThatThrownBy(() -> activityCreationService.create(creator.getEmailNormalized(),
                command(dstTransitionDate, LocalTime.of(0, 30), 60, 10)))
                .isInstanceOf(cl.entrenos.activity.service.InvalidActivityDataException.class)
                .hasMessageContaining("hora no es válida");
        assertThat(activityRepository.count()).isZero();
    }

    private Account saveActivePerson(String email) {
        OffsetDateTime now = OffsetDateTime.now();
        Account account = Account.pendingPerson(email, passwordEncoder.encode("clave-segura-prueba"), now);
        account.applyAdminDecision(ReviewDecision.APPROVE, now);
        account.markEmailVerified(now);
        return accountRepository.saveAndFlush(account);
    }

    private Account saveOrganization(String email, OrganizationVerificationState verificationState) {
        Account account = saveOrganizationAccount(email);
        organizationProfileRepository.saveAndFlush(
                new OrganizationProfile(
                        account.getId(),
                        "Organización de prueba",
                        "12345678-5",
                        email,
                        "Comunitaria",
                        "Responsable de prueba",
                        verificationState));
        return account;
    }

    private Account saveOrganizationAccount(String email) {
        java.util.UUID id = java.util.UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO account (id, account_type, email_normalized, password_hash, status,
                                     email_verified, admin_approved, created_at, version)
                VALUES (?, 'ORGANIZATION', ?, ?, 'ACTIVE', TRUE, TRUE, ?, 0)
                """, id, email, passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now());
        return accountRepository.findById(id).orElseThrow();
    }

    private static CreateActivityCommand command(LocalDate date, LocalTime time, Integer duration, Integer capacity) {
        return new CreateActivityCommand("Actividad de prueba", "Socialización", date, time,
                "Centro comunitario", duration, capacity, null, null);
    }
}
