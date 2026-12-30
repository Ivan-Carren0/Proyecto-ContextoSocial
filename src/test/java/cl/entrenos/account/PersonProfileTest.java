package cl.entrenos.account;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.PersonProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:entrenos-profile-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PersonProfileTest {

    private static final String SUPPORT_NEEDS = "Necesito apoyo al desplazarme";

    @Autowired private AccountRepository accountRepository;
    @Autowired private PersonProfileRepository profileRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MockMvc mockMvc;

    @BeforeEach
    void clearDatabase() {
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
    void personCanReadOwnProfileAndEmailIsNotAnEditableFormField() throws Exception {
        saveActivePerson("persona@ejemplo.cl", "Ana Ejemplo", SUPPORT_NEEDS);

        mockMvc.perform(get("/perfil"))
                .andExpect(status().isOk())
                .andExpect(view().name("account/profile"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("persona@ejemplo.cl")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(SUPPORT_NEEDS)))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("name=\"email\""))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("name=\"accountId\""))))
                .andExpect(model().attribute("profile", org.hamcrest.Matchers.instanceOf(
                        cl.entrenos.account.service.PersonProfileView.class)));
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void personCanUpdateOwnProfileAndForgedIdentityFieldsAreIgnored() throws Exception {
        Account owner = saveActivePerson("persona@ejemplo.cl", "Ana Ejemplo", null);
        Account other = saveActivePerson("otra@ejemplo.cl", "Otra Persona", null);

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "  Ana Actualizada  ")
                        .param("birthYear", "1")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Temuco")
                        .param("interests", "Baile", "Lectura")
                        .param("textSize", "LARGE")
                        .param("supportNeeds", "  " + SUPPORT_NEEDS + "  ")
                        .param("email", "cambiado@ejemplo.cl")
                        .param("accountId", other.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/perfil"));

        PersonProfile updated = profileRepository.findById(owner.getId()).orElseThrow();
        assertThat(updated.getDisplayName()).isEqualTo("Ana Actualizada");
        assertThat(updated.getBirthYear()).isEqualTo(1);
        assertThat(updated.getPersonalGoal()).isEqualTo("Conocer personas nuevas");
        assertThat(updated.getCommune()).isEqualTo("Temuco");
        assertThat(updated.getInterests()).containsExactlyInAnyOrder("Baile", "Lectura");
        assertThat(updated.getTextSize()).isEqualTo(TextSize.LARGE);
        assertThat(updated.getSupportNeeds()).isEqualTo(SUPPORT_NEEDS);
        assertThat(accountRepository.findById(owner.getId()).orElseThrow().getEmailNormalized())
                .isEqualTo("persona@ejemplo.cl");
        assertThat(profileRepository.findById(other.getId()).orElseThrow().getDisplayName())
                .isEqualTo("Otra Persona");
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void profileChangesRequireCsrf() throws Exception {
        saveActivePerson("persona@ejemplo.cl", "Ana Ejemplo", null);

        mockMvc.perform(post("/perfil")
                        .param("displayName", "Ana Cambiada")
                        .param("birthYear", "1940")
                        .param("textSize", "STANDARD"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void rejectsGoalCommuneInterestAndTextSizeOutsideAvailableOptions() throws Exception {
        saveActivePerson("persona@ejemplo.cl", "Ana Ejemplo", null);

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Objetivo inventado")
                        .param("commune", "Temuco")
                        .param("interests", "Lectura")
                        .param("textSize", "STANDARD"))
                .andExpect(status().isOk())
                .andExpect(view().name("account/profile"))
                .andExpect(model().attributeHasFieldErrors("form", "personalGoal"));

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Santiago")
                        .param("interests", "Lectura")
                        .param("textSize", "STANDARD"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "commune"));

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Temuco")
                        .param("interests", "Interés inventado")
                        .param("textSize", "STANDARD"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "interests"));

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Temuco")
                        .param("interests", "Lectura")
                        .param("textSize", "EXTRA_LARGE"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "textSize"));

        assertThat(profileRepository.findById(accountRepository.findByEmailNormalized("persona@ejemplo.cl")
                .orElseThrow().getId()).orElseThrow().getTextSize()).isEqualTo(TextSize.STANDARD);
    }

    @Test
    @WithMockUser(username = "organizacion@ejemplo.cl", roles = "ORGANIZATION")
    void organizationCannotReadOrEditAPersonProfile() throws Exception {
        saveOrganization("organizacion@ejemplo.cl");

        mockMvc.perform(get("/perfil")).andExpect(status().isForbidden());
        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Organización")
                        .param("birthYear", "1940")
                        .param("textSize", "STANDARD"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@ejemplo.cl", roles = "ADMIN")
    void administratorCannotReadOrEditAPersonProfile() throws Exception {
        accountRepository.saveAndFlush(Account.initialAdmin("admin@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now()));

        mockMvc.perform(get("/perfil")).andExpect(status().isForbidden());
        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Administración")
                        .param("birthYear", "1940")
                        .param("textSize", "STANDARD"))
                .andExpect(status().isForbidden());
    }

    @Test
    void publicProfileShowsAccountEmailWithoutSupportNeeds() throws Exception {
        Account person = saveActivePerson("publica@ejemplo.cl", "Persona Pública", SUPPORT_NEEDS);

        mockMvc.perform(get("/personas/" + person.getId() + "/perfil"))
                .andExpect(status().isOk())
                .andExpect(view().name("account/public-profile"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("publica@ejemplo.cl")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Persona Pública")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(SUPPORT_NEEDS))))
                .andExpect(model().attribute("publicProfile",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasProperty("supportNeeds"))));
    }

    @Test
    @WithMockUser(username = "visitante@ejemplo.cl", roles = "PERSON")
    void personalTextSizeAppliesAcrossViewsAndPublicProfileUsesViewersPreference() throws Exception {
        saveActivePerson("visitante@ejemplo.cl", "Persona Visitante", null, TextSize.MEDIUM);
        Account viewedPerson = saveActivePerson("perfil@ejemplo.cl", "Persona Perfil", null, TextSize.LARGE);

        mockMvc.perform(get("/actividades/crear"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-medium\"")));

        mockMvc.perform(get("/personas/" + viewedPerson.getId() + "/perfil"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-medium\"")));
    }

    @Test
    @WithMockUser(username = "persona-sin-perfil@ejemplo.cl", roles = "PERSON")
    void accountWithoutPersonalProfileUsesStandardTextSize() throws Exception {
        OffsetDateTime now = OffsetDateTime.now();
        Account personWithoutProfile = Account.pendingPerson("persona-sin-perfil@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), now);
        personWithoutProfile.applyAdminDecision(ReviewDecision.APPROVE, now);
        personWithoutProfile.markEmailVerified(now);
        accountRepository.saveAndFlush(personWithoutProfile);

        mockMvc.perform(get("/cuenta/acceso"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")));
    }

    @Test
    @WithMockUser(username = "admin@ejemplo.cl", roles = "ADMIN")
    void administrationViewUsesStandardTextSize() throws Exception {
        accountRepository.saveAndFlush(Account.initialAdmin("admin@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now()));

        mockMvc.perform(get("/admin/personas/revision"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")));
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void disablingLocationClearsCoordinatesAndKeepsManualCommune() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl", "Ana Ejemplo", null);
        person.getPersonProfile().updateLocationPreference(true,
                new cl.entrenos.account.domain.LocationCoordinates(
                        new BigDecimal("-38.735"), new BigDecimal("-72.586")));
        accountRepository.saveAndFlush(person);

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Temuco")
                        .param("interests", "Lectura")
                        .param("textSize", "STANDARD")
                        .param("locationEnabled", "false"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/perfil"));

        PersonProfile updated = profileRepository.findById(person.getId()).orElseThrow();
        assertThat(updated.isLocationEnabled()).isFalse();
        assertThat(updated.getApproximateLatitude()).isNull();
        assertThat(updated.getApproximateLongitude()).isNull();
        assertThat(updated.getCommune()).isEqualTo("Temuco");
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void personCanEnableAndSaveApproximateLocationFromOwnProfile() throws Exception {
        Account person = saveActivePerson("persona@ejemplo.cl", "Ana Ejemplo", null);

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Temuco")
                        .param("interests", "Lectura")
                        .param("textSize", "LARGE")
                        .param("locationEnabled", "true")
                        .param("approximateLatitude", "-38.73504")
                        .param("approximateLongitude", "-72.58606"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/perfil"));

        PersonProfile updated = profileRepository.findById(person.getId()).orElseThrow();
        assertThat(updated.isLocationEnabled()).isTrue();
        assertThat(updated.getApproximateLatitude()).isEqualByComparingTo("-38.7350");
        assertThat(updated.getApproximateLongitude()).isEqualByComparingTo("-72.5861");
        assertThat(updated.getCommune()).isEqualTo("Temuco");
        assertThat(updated.getTextSize()).isEqualTo(TextSize.LARGE);
    }

    @Test
    @WithMockUser(username = "persona@ejemplo.cl", roles = "PERSON")
    void profileRejectsIncompleteAndOutOfRangeLocationPairs() throws Exception {
        saveActivePerson("persona@ejemplo.cl", "Ana Ejemplo", null);

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Temuco")
                        .param("interests", "Lectura")
                        .param("textSize", "STANDARD")
                        .param("locationEnabled", "true")
                        .param("approximateLatitude", "-38.735"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "locationEnabled"));

        mockMvc.perform(post("/perfil").with(csrf())
                        .param("displayName", "Ana Ejemplo")
                        .param("birthYear", "1940")
                        .param("personalGoal", "Conocer personas nuevas")
                        .param("commune", "Temuco")
                        .param("interests", "Lectura")
                        .param("textSize", "STANDARD")
                        .param("locationEnabled", "true")
                        .param("approximateLatitude", "-91")
                        .param("approximateLongitude", "-72.5"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "locationEnabled"));
    }

    @Test
    @WithMockUser(username = "admin@ejemplo.cl", roles = "ADMIN")
    void storedCoordinatesAreAbsentFromPublicAndAdministrativeViews() throws Exception {
        Account publicPerson = saveActivePerson("publica@ejemplo.cl", "Persona Pública", SUPPORT_NEEDS);
        publicPerson.getPersonProfile().updateLocationPreference(true,
                new cl.entrenos.account.domain.LocationCoordinates(
                        new BigDecimal("-38.735"), new BigDecimal("-72.586")));
        accountRepository.saveAndFlush(publicPerson);

        OffsetDateTime now = OffsetDateTime.now();
        Account pendingPerson = Account.pendingPerson("pendiente@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), now);
        PersonProfile pendingProfile = new PersonProfile("Persona Pendiente", 1940,
                "Conocer personas nuevas", "Temuco", Set.of("Lectura"));
        pendingProfile.updateLocationPreference(true,
                new cl.entrenos.account.domain.LocationCoordinates(
                        new BigDecimal("-38.735"), new BigDecimal("-72.586")));
        pendingPerson.attachPersonProfile(pendingProfile);
        accountRepository.saveAndFlush(pendingPerson);
        accountRepository.saveAndFlush(Account.initialAdmin("admin@ejemplo.cl",
                passwordEncoder.encode("clave-segura-prueba"), now));

        mockMvc.perform(get("/personas/" + publicPerson.getId() + "/perfil"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7350"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-72.5861"))));
        mockMvc.perform(get("/admin/personas/revision"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7350"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-72.5861"))));
    }

    private Account saveActivePerson(String email, String displayName, String supportNeeds) {
        return saveActivePerson(email, displayName, supportNeeds, TextSize.STANDARD);
    }

    private Account saveActivePerson(String email, String displayName, String supportNeeds, TextSize textSize) {
        OffsetDateTime now = OffsetDateTime.now();
        Account account = Account.pendingPerson(email, passwordEncoder.encode("clave-segura-prueba"), now);
        account.attachPersonProfile(new PersonProfile(displayName, 1940, "Conocer personas nuevas", "Temuco",
                Set.of("Lectura"), textSize, supportNeeds));
        account.applyAdminDecision(ReviewDecision.APPROVE, now);
        account.markEmailVerified(now);
        return accountRepository.saveAndFlush(account);
    }

    private void saveOrganization(String email) {
        jdbcTemplate.update("insert into account (id, account_type, email_normalized, password_hash, status, "
                        + "email_verified, admin_approved, created_at, version) values (?, 'ORGANIZATION', ?, ?, "
                        + "'ACTIVE', TRUE, TRUE, ?, 0)",
                UUID.randomUUID(), email, passwordEncoder.encode("clave-segura-prueba"), OffsetDateTime.now());
    }
}
