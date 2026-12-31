package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ActivitySupportNeedsIntegrationTest.ClockConfiguration.class)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:rf18-integration-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class ActivitySupportNeedsIntegrationTest {

    private static final Instant BASE =
            Instant.parse("2026-12-31T12:00:00Z");

    private static final String PASSWORD = "ClavePrueba2026!";

    private static final String PRIVATE_NEEDS =
            "Necesidad privada de apoyo RF18";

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MutableClock clock;

    private Account person;
    private Account organizer;
    private Account outsider;
    private Activity activity;
    private String passwordHash;

    @BeforeEach
    void setUp() {
        clock.setInstant(BASE);

        passwordHash = passwordEncoder.encode(PASSWORD);

        person = savePerson(
                "Participante", PRIVATE_NEEDS);

        organizer = savePerson(
                "Organizador", null);

        outsider = savePerson(
                "Otra persona", "Otra necesidad privada");

        activity = saveActivity(organizer);

        enrollmentRepository.saveAndFlush(
                new ActivityEnrollment(person, activity, now()));
    }

    @Test
    void supportNeedsArePrivateByDefault() throws Exception {

        mockMvc.perform(get(ownConsentUrl(activity))
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.supportNeeds")
                        .value(PRIVATE_NEEDS))
                .andExpect(jsonPath("$.shareSupportNeeds").value(false));

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void participantCanGrantAndRevokeConsent() throws Exception {

        changeConsent(activity, true);

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].displayName")
                        .value("Participante"))
                .andExpect(jsonPath("$[0].supportNeeds")
                        .value(PRIVATE_NEEDS));

        changeConsent(activity, false);

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void consentDoesNotApplyToOtherActivities() throws Exception {

        Activity secondActivity = saveActivity(organizer);

        enrollmentRepository.saveAndFlush(
                new ActivityEnrollment(person, secondActivity, now()));

        changeConsent(activity, true);

        mockMvc.perform(get(organizerUrl(secondActivity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void otherParticipantsCannotAccessSharedSupportNeeds()
            throws Exception {

        enrollmentRepository.saveAndFlush(
                new ActivityEnrollment(outsider, activity, now()));

        changeConsent(activity, true);

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(outsider.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousVisitorsAndAdministratorsCannotAccessSupportNeeds()
            throws Exception {

        changeConsent(activity, true);

        mockMvc.perform(get(organizerUrl(activity)))
                .andExpect(status().isUnauthorized());

        Account admin = accountRepository.saveAndFlush(
                Account.initialAdmin(
                        uniqueEmail(), passwordHash, now()));

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(admin.getEmailNormalized())
                                .roles("ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonEnrolledPersonCannotGrantConsent() throws Exception {

        mockMvc.perform(post(ownConsentUrl(activity))
                        .with(user(outsider.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shareSupportNeeds": true}
                                """))
                .andExpect(status().isForbidden());

        assertThat(enrollmentRepository
                .findByPerson_IdAndActivity_Id(
                        person.getId(), activity.getId())
                .orElseThrow()
                .isShareSupportNeeds())
                .isFalse();
    }

    @Test
    void missingConsentValueIsRejected() throws Exception {

        mockMvc.perform(post(ownConsentUrl(activity))
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void consentApiRequiresCsrf() throws Exception {

        mockMvc.perform(post(ownConsentUrl(activity))
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shareSupportNeeds\":true}"))
                .andExpect(status().isForbidden());

        assertThat(enrollmentRepository
                .findByPerson_IdAndActivity_Id(
                        person.getId(), activity.getId())
                .orElseThrow()
                .isShareSupportNeeds())
                .isFalse();
    }

    @Test
    void cancellationRemovesAccessAndReenrollmentDoesNotRestoreConsent()
            throws Exception {

        changeConsent(activity, true);

        mockMvc.perform(post("/api/mi/inscripciones/"
                        + activity.getId() + "/cancelacion")
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(post("/api/actividades/"
                        + activity.getId() + "/inscripcion")
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().is2xxSuccessful());

        mockMvc.perform(get(ownConsentUrl(activity))
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shareSupportNeeds").value(false));

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void consentExpiresAtExactActivityEnd() throws Exception {

        changeConsent(activity, true);

        Instant endsAt = activity.getStartsAt()
                .plusMinutes(activity.getDurationMinutes())
                .toInstant();

        clock.setInstant(endsAt.minusSeconds(1));

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        clock.setInstant(endsAt);

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ownConsentUrl(activity))
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isForbidden());
    }

    @Test
    void cancelledActivityPreventsAccess() throws Exception {

        changeConsent(activity, true);

        jdbcTemplate.update("""
                UPDATE activity
                SET status = 'CANCELLED'
                WHERE id = ?
                """, activity.getId());

        mockMvc.perform(get(organizerUrl(activity))
                        .with(user(organizer.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ownConsentUrl(activity))
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON")))
                .andExpect(status().isForbidden());
    }

    @Test
    void organizationLosesAccessWhenVerificationIsRevoked()
            throws Exception {

        Account organization = Account.pendingOrganization(
                uniqueEmail(), passwordHash, now());

        organization.applyOrganizationDecision(
                ReviewDecision.APPROVE);

        accountRepository.saveAndFlush(organization);

        OrganizationProfile profile = new OrganizationProfile(
                organization.getId(),
                "Organización RF18",
                "12345678-5",
                organization.getEmailNormalized(),
                "Salud",
                "Responsable de prueba",
                OrganizationVerificationState.VERIFIED);

        organizationRepository.saveAndFlush(profile);

        Activity organizationActivity =
                saveActivity(organization);

        enrollmentRepository.saveAndFlush(
                new ActivityEnrollment(
                        person, organizationActivity, now()));

        changeConsent(organizationActivity, true);

        mockMvc.perform(get(organizerUrl(organizationActivity))
                        .with(user(organization.getEmailNormalized())
                                .roles("ORGANIZATION")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].supportNeeds")
                        .value(PRIVATE_NEEDS));

        profile.revokeVerification();

        organizationRepository.saveAndFlush(profile);

        mockMvc.perform(get(organizerUrl(organizationActivity))
                        .with(user(organization.getEmailNormalized())
                                .roles("ORGANIZATION")))
                .andExpect(status().isForbidden());
    }

    @Test
    void publicViewsDoNotExposeSupportNeeds() throws Exception {

        changeConsent(activity, true);

        mockMvc.perform(get("/actividades/" + activity.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        not(containsString(PRIVATE_NEEDS))));

        mockMvc.perform(get("/personas/"
                        + person.getId() + "/perfil"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        not(containsString(PRIVATE_NEEDS))));
    }

    @Test
    @DirtiesContext(
            methodMode = DirtiesContext.MethodMode.BEFORE_METHOD)
    void realBrowserFormRequiresCsrfAndCanGrantConsent()
            throws Exception {

        MvcResult loginPage = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCsrfCookie = loginPage.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(loginCsrfCookie).isNotNull();

        String loginCsrfToken = extractCsrfToken(
                loginPage.getResponse().getContentAsString());

        MvcResult loginResult = mockMvc.perform(post("/login")
                        .cookie(loginCsrfCookie)
                        .param("_csrf", loginCsrfToken)
                        .param("username", person.getEmailNormalized())
                        .param("password", PASSWORD)
                        .param("accountType", "PERSON"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cuenta/acceso"))
                .andReturn();

        Cookie authCookie = loginResult.getResponse()
                .getCookie("ENTRENOS_AUTH");

        assertThat(authCookie).isNotNull();

        String pageUrl = "/actividades/"
                + activity.getId() + "/necesidades-apoyo";

        MvcResult formResult = mockMvc.perform(
                        get(pageUrl).cookie(authCookie))
                .andExpect(status().isOk())
                .andExpect(view().name("activity/support-needs"))
                .andReturn();

        Cookie csrfCookie = formResult.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(csrfCookie).isNotNull();

        String html = formResult.getResponse()
                .getContentAsString();

        String csrfToken = extractCsrfToken(
                extractForm(html, pageUrl));

        mockMvc.perform(post(pageUrl)
                        .cookie(authCookie, csrfCookie)
                        .param("shareSupportNeeds", "true"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(pageUrl)
                        .cookie(authCookie, csrfCookie)
                        .param("_csrf", csrfToken)
                        .param("shareSupportNeeds", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(pageUrl));

        assertThat(enrollmentRepository
                .findByPerson_IdAndActivity_Id(
                        person.getId(), activity.getId())
                .orElseThrow()
                .isShareSupportNeeds())
                .isTrue();
    }

    private void changeConsent(
            Activity activity, boolean share) throws Exception {

        mockMvc.perform(post(ownConsentUrl(activity))
                        .with(user(person.getEmailNormalized())
                                .roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shareSupportNeeds\":" + share + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shareSupportNeeds").value(share));
    }

    private Account savePerson(
            String name, String needs) {

        Account account = Account.pendingPerson(
                uniqueEmail(), passwordHash, now());

        account.markEmailVerified(now());

        account.applyAdminDecision(
                ReviewDecision.APPROVE, now());

        account = accountRepository.saveAndFlush(account);

        account.attachPersonProfile(
                new PersonProfile(
                        name,
                        1980,
                        null,
                        "Temuco",
                        Set.of(),
                        TextSize.STANDARD,
                        needs));

        return accountRepository.saveAndFlush(account);
    }

    private Activity saveActivity(Account creator) {
        return activityRepository.saveAndFlush(new Activity(
                creator,
                "Actividad RF18",
                "Socialización",
                "Actividad de prueba",
                now().plusDays(2),
                60,
                10,
                "Temuco",
                Set.of(),
                now()));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    private String uniqueEmail() {
        return UUID.randomUUID() + "@ejemplo.cl";
    }

    private String ownConsentUrl(Activity activity) {
        return "/api/mi/inscripciones/"
                + activity.getId() + "/necesidades-apoyo";
    }

    private String organizerUrl(Activity activity) {
        return "/api/actividades/"
                + activity.getId() + "/necesidades-apoyo";
    }

    private String extractForm(String html, String action) {

        Pattern pattern = Pattern.compile(
                "<form\\b[^>]*action=\""
                        + Pattern.quote(action)
                        + "\"[^>]*>(.*?)</form>",
                Pattern.DOTALL);

        Matcher matcher = pattern.matcher(html);

        assertThat(matcher.find()).isTrue();

        return matcher.group(1);
    }

    private String extractCsrfToken(String html) {

        Pattern pattern = Pattern.compile(
                "name\\s*=\\s*\"_csrf\"\\s+value\\s*=\\s*\"([^\"]+)\"");

        Matcher matcher = pattern.matcher(html);

        assertThat(matcher.find())
                .as("El formulario debe incluir el token CSRF")
                .isTrue();

        return matcher.group(1);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        MutableClock rf18Clock() {
            return new MutableClock(
                    new AtomicReference<>(BASE),
                    ZoneOffset.UTC);
        }
    }

    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        MutableClock(
                AtomicReference<Instant> current,
                ZoneId zone) {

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
