package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.OrganizationVerificationService;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.OrganizationPostCategory;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationPostRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.InvalidOrganizationPostException;
import cl.entrenos.activity.service.OrganizationPostCommand;
import cl.entrenos.activity.service.OrganizationPostService;
import cl.entrenos.activity.service.OrganizationPostView;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties =
        "spring.datasource.url=jdbc:h2:mem:entrenos-rf09-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrganizationPostHighlightTest {

    private static final String OWNER_EMAIL =
            "salud-rf09@ejemplo.cl";

    private static final String OTHER_EMAIL =
            "otra-rf09@ejemplo.cl";

    private static final String ADMIN_EMAIL =
            "admin-rf09@ejemplo.cl";

    private static final String PASSWORD =
            "PruebaSegura123";

    private static final String MANAGEMENT_URL =
            "/organizaciones/novedades";

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private OrganizationProfileRepository profileRepository;

    @Autowired
    private ActivityRepository activityRepository;

    @Autowired
    private OrganizationPostRepository postRepository;

    @Autowired
    private OrganizationPostService postService;

    @Autowired
    private OrganizationVerificationService verificationService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Clock clock;

    @MockitoBean
    private JavaMailSender mailSender;

    private String passwordHash;

    @BeforeEach
    void setUp() {

        clearDatabase();

        passwordHash = passwordEncoder.encode(PASSWORD);
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @ParameterizedTest
    @CsvSource({
            "Salud, true",
            "'Municipal y servicios públicos', true",
            "'Comunitarias, culturales, educativas y deportivas', false",
            "'Fundaciones, ONG y clubes de personas mayores', false",
            "'Otros servicios comunitarios', false"
    })
    void shouldApplyOrganizationTypePermissionMatrix(
            String organizationType,
            boolean authorized) throws Exception {

        Account organization = createOrganization(
                OWNER_EMAIL,
                organizationType,
                "12345678-5",
                true
        );

        UUID postId = createPost(
                organization,
                "Novedad comunitaria"
        );

        assertThat(postService.canPublish(OWNER_EMAIL))
                .isTrue();

        assertThat(postService.canHighlight(OWNER_EMAIL))
                .isEqualTo(authorized);

        assertThat(isHighlighted(postId)).isFalse();

        String action = highlightUrl(postId);

        String html = mockMvc.perform(
                        get(MANAGEMENT_URL)
                                .with(user(OWNER_EMAIL)
                                        .roles("ORGANIZATION"))
                )
                .andExpect(status().isOk())
                .andExpect(model().attribute(
                        "canHighlight",
                        authorized
                ))
                .andReturn()
                .getResponse()
                .getContentAsString();

        if (authorized) {

            assertThat(html).contains(
                    "action=\"" + action + "\""
            );

            mockMvc.perform(
                            post(action)
                                    .with(user(OWNER_EMAIL)
                                            .roles("ORGANIZATION"))
                                    .with(csrf())
                                    .param("highlighted", "true")
                    )
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl(MANAGEMENT_URL));

            assertThat(isHighlighted(postId)).isTrue();

        } else {

            assertThat(html).doesNotContain(
                    "action=\"" + action + "\""
            );

            mockMvc.perform(
                            post(action)
                                    .with(user(OWNER_EMAIL)
                                            .roles("ORGANIZATION"))
                                    .with(csrf())
                                    .param("highlighted", "true")
                    )
                    .andExpect(status().isForbidden());

            assertThat(isHighlighted(postId)).isFalse();
        }
    }

    @Test
    void shouldShowHighlightedPostsFirstAndPreserveChronologicalOrder() {

        Account organization = createHealthOrganization();

        UUID oldHighlighted = createPost(
                organization,
                "Destacada antigua"
        );

        UUID newHighlighted = createPost(
                organization,
                "Destacada reciente"
        );

        UUID oldRegular = createPost(
                organization,
                "Normal antigua"
        );

        UUID newRegular = createPost(
                organization,
                "Normal reciente"
        );

        changePublishedAt(oldHighlighted, now().minusMinutes(40));
        changePublishedAt(newHighlighted, now().minusMinutes(30));
        changePublishedAt(oldRegular, now().minusMinutes(20));
        changePublishedAt(newRegular, now().minusMinutes(10));

        postService.setHighlighted(
                OWNER_EMAIL,
                oldHighlighted,
                true
        );

        postService.setHighlighted(
                OWNER_EMAIL,
                newHighlighted,
                true
        );

        assertThat(postService.getFeed())
                .extracting(OrganizationPostView::id)
                .containsExactly(
                        newHighlighted,
                        oldHighlighted,
                        newRegular,
                        oldRegular
                );
    }

    @Test
    void shouldToggleHighlightWithoutChangingPublicationData() {

        Account organization = createHealthOrganization();

        UUID postId = createPost(
                organization,
                "Jornada de salud"
        );

        OrganizationPostView original =
                postService.getMyPost(OWNER_EMAIL, postId);

        postService.setHighlighted(
                OWNER_EMAIL,
                postId,
                true
        );

        OrganizationPostView highlighted =
                postService.getMyPost(OWNER_EMAIL, postId);

        assertThat(highlighted.highlighted()).isTrue();

        assertThat(highlighted)
                .usingRecursiveComparison()
                .ignoringFields("highlighted")
                .isEqualTo(original);

        postService.setHighlighted(
                OWNER_EMAIL,
                postId,
                false
        );

        assertThat(postService.getMyPost(OWNER_EMAIL, postId))
                .isEqualTo(original);

        assertThat(isHighlighted(postId)).isFalse();
    }

    @Test
    void shouldRejectHighlightChangesFromAnotherOrganization()
            throws Exception {

        Account owner = createHealthOrganization();

        createOrganization(
                OTHER_EMAIL,
                "Municipal y servicios públicos",
                "6000000-K",
                true
        );

        UUID postId = createPost(
                owner,
                "Publicación propia"
        );

        mockMvc.perform(
                        post(highlightUrl(postId))
                                .with(user(OTHER_EMAIL)
                                        .roles("ORGANIZATION"))
                                .with(csrf())
                                .param("highlighted", "true")
                )
                .andExpect(status().isNotFound());

        assertThat(isHighlighted(postId)).isFalse();

        postService.setHighlighted(
                OWNER_EMAIL,
                postId,
                true
        );

        mockMvc.perform(
                        post(highlightUrl(postId))
                                .with(user(OTHER_EMAIL)
                                        .roles("ORGANIZATION"))
                                .with(csrf())
                                .param("highlighted", "false")
                )
                .andExpect(status().isNotFound());

        assertThat(isHighlighted(postId)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERSON", "ADMIN"})
    void shouldRejectHighlightRequestsFromOtherRoles(
            String role) throws Exception {

        Account organization = createHealthOrganization();

        UUID postId = createPost(
                organization,
                "Publicación protegida"
        );

        mockMvc.perform(
                        post(highlightUrl(postId))
                                .with(user("usuario-rf09@ejemplo.cl")
                                        .roles(role))
                                .with(csrf())
                                .param("highlighted", "true")
                )
                .andExpect(status().isForbidden());

        assertThat(isHighlighted(postId)).isFalse();
    }

    @Test
    void shouldRejectPendingOrganizations()
            throws Exception {

        Account owner = createHealthOrganization();

        createOrganization(
                OTHER_EMAIL,
                "Municipal y servicios públicos",
                "6000000-K",
                false
        );

        UUID postId = createPost(
                owner,
                "Novedad vigente"
        );

        mockMvc.perform(
                        post(highlightUrl(postId))
                                .with(user(OTHER_EMAIL)
                                        .roles("ORGANIZATION"))
                                .with(csrf())
                                .param("highlighted", "true")
                )
                .andExpect(status().isForbidden());

        assertThat(isHighlighted(postId)).isFalse();
    }

    @Test
    void shouldHideHighlightedPostsAfterVerificationRevocation()
            throws Exception {

        Account organization = createHealthOrganization();

        accountRepository.saveAndFlush(
                Account.initialAdmin(
                        ADMIN_EMAIL,
                        passwordHash,
                        now()
                )
        );

        UUID postId = createPost(
                organization,
                "Novedad destacada"
        );

        postService.setHighlighted(
                OWNER_EMAIL,
                postId,
                true
        );

        assertThat(postService.getFeed())
                .extracting(OrganizationPostView::id)
                .contains(postId);

        verificationService.revokeOrganization(
                organization.getId(),
                ADMIN_EMAIL,
                "Incumplimiento de las normas"
        );

        assertThat(postService.canHighlight(OWNER_EMAIL))
                .isFalse();

        assertThat(postService.getFeed())
                .extracting(OrganizationPostView::id)
                .doesNotContain(postId);

        mockMvc.perform(
                        post(highlightUrl(postId))
                                .with(user(OWNER_EMAIL)
                                        .roles("ORGANIZATION"))
                                .with(csrf())
                                .param("highlighted", "true")
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectHighlightChangesForExpiredOrCancelledPosts(
            boolean expired) throws Exception {

        Account organization = createHealthOrganization();

        UUID regularPost = createPost(
                organization,
                "Novedad normal"
        );

        UUID highlightedPost = createPost(
                organization,
                "Novedad destacada"
        );

        postService.setHighlighted(
                OWNER_EMAIL,
                highlightedPost,
                true
        );

        makePostUnavailable(regularPost, expired);
        makePostUnavailable(highlightedPost, expired);

        assertThatThrownBy(() ->
                postService.setHighlighted(
                        OWNER_EMAIL,
                        regularPost,
                        true
                )
        ).isInstanceOf(InvalidOrganizationPostException.class);

        assertThat(isHighlighted(regularPost)).isFalse();

        mockMvc.perform(
                        post(highlightUrl(highlightedPost))
                                .with(user(OWNER_EMAIL)
                                        .roles("ORGANIZATION"))
                                .with(csrf())
                                .param("highlighted", "false")
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(MANAGEMENT_URL))
                .andExpect(flash().attributeExists("errorMessage"));

        assertThat(isHighlighted(highlightedPost)).isTrue();

        assertThat(postService.getFeed())
                .extracting(OrganizationPostView::id)
                .doesNotContain(regularPost, highlightedPost);
    }

    @Test
    void shouldRejectHighlightChangesWithoutCsrfToken()
            throws Exception {

        Account organization = createHealthOrganization();

        UUID postId = createPost(
                organization,
                "Publicación protegida"
        );

        mockMvc.perform(
                        post(highlightUrl(postId))
                                .with(user(OWNER_EMAIL)
                                        .roles("ORGANIZATION"))
                                .param("highlighted", "true")
                )
                .andExpect(status().isForbidden());

        assertThat(isHighlighted(postId)).isFalse();
    }

    @Test
    @DirtiesContext(
            methodMode = DirtiesContext.MethodMode.BEFORE_METHOD
    )
    void shouldHighlightAndUnhighlightUsingRealCsrfTokenFromForm()
            throws Exception {

        Account organization = createHealthOrganization();

        UUID postId = createPost(
                organization,
                "Jornada de vacunación"
        );

        String action = highlightUrl(postId);

        MvcResult loginPage = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCsrfCookie = loginPage.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(loginCsrfCookie).isNotNull();

        String loginCsrfToken = extractInputValue(
                loginPage.getResponse().getContentAsString(),
                "_csrf"
        );

        MvcResult loginResult = mockMvc.perform(
                        post("/login")
                                .cookie(loginCsrfCookie)
                                .param("_csrf", loginCsrfToken)
                                .param("username", OWNER_EMAIL)
                                .param("password", PASSWORD)
                                .param("accountType", "ORGANIZATION")
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cuenta/acceso"))
                .andReturn();

        Cookie authCookie = loginResult.getResponse()
                .getCookie("ENTRENOS_AUTH");

        assertThat(authCookie).isNotNull();

        MvcResult managementResult = mockMvc.perform(
                        get(MANAGEMENT_URL).cookie(authCookie)
                )
                .andExpect(status().isOk())
                .andReturn();

        Cookie csrfCookie = managementResult.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(csrfCookie).isNotNull();

        String form = extractForm(
                managementResult.getResponse().getContentAsString(),
                action
        );

        String csrfToken = extractInputValue(form, "_csrf");
        String highlightedValue = extractInputValue(form, "highlighted");

        assertThat(highlightedValue).isEqualTo("true");

        mockMvc.perform(
                        post(action)
                                .cookie(authCookie, csrfCookie)
                                .param("_csrf", csrfToken)
                                .param("highlighted", highlightedValue)
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(MANAGEMENT_URL));

        assertThat(isHighlighted(postId)).isTrue();

        mockMvc.perform(get("/novedades"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        containsString("Publicación destacada")
                ));

        MvcResult updatedManagement = mockMvc.perform(
                        get(MANAGEMENT_URL)
                                .cookie(authCookie, csrfCookie)
                )
                .andExpect(status().isOk())
                .andExpect(content().string(
                        containsString("Quitar destacado")
                ))
                .andReturn();

        Cookie refreshedCsrfCookie = updatedManagement.getResponse()
                .getCookie("XSRF-TOKEN");

        if (refreshedCsrfCookie != null) {
            csrfCookie = refreshedCsrfCookie;
        }

        String updatedForm = extractForm(
                updatedManagement.getResponse().getContentAsString(),
                action
        );

        String updatedCsrfToken = extractInputValue(
                updatedForm,
                "_csrf"
        );

        String updatedHighlightedValue = extractInputValue(
                updatedForm,
                "highlighted"
        );

        assertThat(updatedHighlightedValue).isEqualTo("false");

        mockMvc.perform(
                        post(action)
                                .cookie(authCookie, csrfCookie)
                                .param("_csrf", updatedCsrfToken)
                                .param("highlighted", updatedHighlightedValue)
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(MANAGEMENT_URL));

        assertThat(isHighlighted(postId)).isFalse();

        assertThat(postService.getFeed())
                .singleElement()
                .satisfies(publication ->
                        assertThat(publication.highlighted()).isFalse()
                );
    }

    private Account createHealthOrganization() {

        return createOrganization(
                OWNER_EMAIL,
                "Salud",
                "12345678-5",
                true
        );
    }

    private Account createOrganization(
            String email,
            String organizationType,
            String rut,
            boolean verified) {

        Account account = Account.pendingOrganization(
                email,
                passwordHash,
                now()
        );

        if (verified) {

            account.applyOrganizationDecision(
                    ReviewDecision.APPROVE
            );
        }

        account = accountRepository.saveAndFlush(account);

        OrganizationProfile profile = new OrganizationProfile(
                account.getId(),
                "Organización " + organizationType,
                rut,
                email,
                organizationType,
                "Responsable RF-09",
                verified
                        ? OrganizationVerificationState.VERIFIED
                        : OrganizationVerificationState.PENDING
        );

        profileRepository.saveAndFlush(profile);

        return account;
    }

    private UUID createPost(
            Account organization,
            String title) {

        Activity activity = new Activity(
                organization,
                "Actividad comunitaria",
                "Socialización",
                "Actividad de prueba",
                now().plusDays(2),
                60,
                20,
                "Centro comunitario",
                Set.of(),
                now()
        );

        activity = activityRepository.saveAndFlush(activity);

        OrganizationPostCommand command =
                new OrganizationPostCommand(
                        activity.getId(),
                        OrganizationPostCategory.ACTIVIDADES_SERVICIOS,
                        title,
                        "Información para la comunidad",
                        "Temuco"
                );

        return postService.create(
                organization.getEmailNormalized(),
                command
        );
    }

    private boolean isHighlighted(UUID postId) {

        return postRepository.findById(postId)
                .orElseThrow()
                .isHighlighted();
    }

    private void changePublishedAt(
            UUID postId,
            OffsetDateTime publishedAt) {

        jdbcTemplate.update(
                "UPDATE organization_post SET published_at = ? WHERE id = ?",
                publishedAt,
                postId
        );
    }

    private void makePostUnavailable(
            UUID postId,
            boolean expired) {

        UUID activityId = jdbcTemplate.queryForObject(
                "SELECT activity_id FROM organization_post WHERE id = ?",
                UUID.class,
                postId
        );

        if (expired) {

            jdbcTemplate.update(
                    "UPDATE activity SET starts_at = ? WHERE id = ?",
                    now().plusHours(2),
                    activityId
            );

        } else {

            jdbcTemplate.update(
                    "UPDATE activity SET status = 'CANCELLED' WHERE id = ?",
                    activityId
            );
        }
    }

    private String highlightUrl(UUID postId) {

        return MANAGEMENT_URL + "/" + postId + "/destacado";
    }

    private String extractForm(
            String html,
            String action) {

        Pattern pattern = Pattern.compile(
                "<form\\b[^>]*action=\""
                        + Pattern.quote(action)
                        + "\"[^>]*>(.*?)</form>",
                Pattern.DOTALL
        );

        Matcher matcher = pattern.matcher(html);

        assertThat(matcher.find())
                .as("Debe existir el formulario " + action)
                .isTrue();

        return matcher.group(1);
    }

    private String extractInputValue(
            String html,
            String name) {

        Pattern pattern = Pattern.compile(
                "name\\s*=\\s*\""
                        + Pattern.quote(name)
                        + "\"\\s+value\\s*=\\s*\"([^\"]+)\""
        );

        Matcher matcher = pattern.matcher(html);

        assertThat(matcher.find())
                .as("Debe existir el campo " + name)
                .isTrue();

        return matcher.group(1);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).withNano(0);
    }

    private void clearDatabase() {

        jdbcTemplate.update(
                "DELETE FROM organization_post"
        );

        jdbcTemplate.update(
                "DELETE FROM organization_verification_revocation"
        );

        jdbcTemplate.update(
                "DELETE FROM admin_account_review"
        );

        jdbcTemplate.update(
                "DELETE FROM auth_rate_limit"
        );

        jdbcTemplate.update("""
                DELETE FROM account
                WHERE email_normalized LIKE '%-rf09@ejemplo.cl'
                """);
    }
}