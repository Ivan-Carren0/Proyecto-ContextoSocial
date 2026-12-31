package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.OrganizationVerificationService;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationPost;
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

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.Cookie;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties =
        "spring.datasource.url=jdbc:h2:mem:entrenos-rf08-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrganizationPostTest {

    private static final String OWNER_EMAIL = "org-rf08@ejemplo.cl";
    private static final String OTHER_EMAIL = "otra-rf08@ejemplo.cl";
    private static final String ADMIN_EMAIL = "admin-rf08@ejemplo.cl";
    private static final String PASSWORD = "PruebaSegura123";

    private static final String MANAGEMENT_URL = "/organizaciones/novedades";
    private static final String CREATE_URL = MANAGEMENT_URL + "/crear";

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

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @MockitoBean
    private JavaMailSender mailSender;

    private Account owner;
    private Account other;

    @BeforeEach
    void setUp() {

        clearDatabase();

        String passwordHash = passwordEncoder.encode(PASSWORD);

        owner = createVerifiedOrganization(
                OWNER_EMAIL,
                "Organización RF-08",
                "12345678-5",
                passwordHash
        );

        other = createVerifiedOrganization(
                OTHER_EMAIL,
                "Otra organización",
                "6000000-K",
                passwordHash
        );

        accountRepository.saveAndFlush(
                Account.initialAdmin(
                        ADMIN_EMAIL,
                        passwordHash,
                        now()
                )
        );
    }

    @AfterEach
    void tearDown() {
        clearDatabase();
    }

    @Test
    void shouldDisplayPublicFeed() throws Exception {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        postService.create(
                OWNER_EMAIL,
                command(activity.getId(), "Jornada comunitaria")
        );

        mockMvc.perform(get("/novedades"))
                .andExpect(status().isOk())
                .andExpect(view().name("news/feed"))
                .andExpect(content().string(
                        containsString("Jornada comunitaria")
                ))
                .andExpect(content().string(
                        containsString("Organización RF-08")
                ));
    }

    @Test
    @Transactional
    void publicFeedLoadsCreatorsInTheFeedQueryAndPreservesPublishedAtOrdering() {

        Activity ownerActivity = createActivity(owner, now().plusDays(2));
        Activity otherActivity = createActivity(other, now().plusDays(2));
        UUID ownerPostId = postService.create(OWNER_EMAIL,
                command(ownerActivity.getId(), "Novedad de la organización"));
        UUID otherPostId = postService.create(OTHER_EMAIL,
                command(otherActivity.getId(), "Novedad de otra organización"));
        jdbcTemplate.update("UPDATE organization_post SET published_at = ? WHERE id = ?",
                now().minusMinutes(40), ownerPostId);
        jdbcTemplate.update("UPDATE organization_post SET published_at = ? WHERE id = ?",
                now().minusMinutes(10), otherPostId);

        entityManager.clear();
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean statisticsWereEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);

        try {
            statistics.clear();
            var feed = postService.getFeed();

            assertThat(statistics.getEntityFetchCount())
                    .as("El feed no debe cargar activity.creator con consultas diferidas por organización")
                    .isZero();
            assertThat(feed).extracting(OrganizationPostView::title)
                    .containsExactly("Novedad de otra organización", "Novedad de la organización");
            assertThat(feed).extracting(OrganizationPostView::organizationName)
                    .containsExactly("Otra organización", "Organización RF-08");
        } finally {
            statistics.setStatisticsEnabled(statisticsWereEnabled);
        }
    }

    @Test
    @WithMockUser(
            username = "persona@ejemplo.cl",
            roles = "PERSON"
    )
    void shouldPreventPersonsFromManagingOrganizationPosts()
            throws Exception {

        mockMvc.perform(get(MANAGEMENT_URL))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(CREATE_URL))
                .andExpect(status().isForbidden());
    }

    @Test
    @DirtiesContext(
            methodMode = DirtiesContext.MethodMode.BEFORE_METHOD
    )
    void shouldCreatePostUsingRealCsrfTokenFromForm()
            throws Exception {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        MvcResult loginPage = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andReturn();

        Cookie loginCsrfCookie = loginPage.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(loginCsrfCookie).isNotNull();

        String loginCsrfToken = extractCsrfToken(
                loginPage.getResponse().getContentAsString()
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

        MvcResult formResult = mockMvc.perform(
                        get(CREATE_URL).cookie(authCookie)
                )
                .andExpect(status().isOk())
                .andExpect(view().name("news/form"))
                .andReturn();

        Cookie csrfCookie = formResult.getResponse()
                .getCookie("XSRF-TOKEN");

        assertThat(csrfCookie).isNotNull();

        String csrfToken = extractCsrfToken(
                formResult.getResponse().getContentAsString()
        );

        mockMvc.perform(
                        publicationRequest(
                                MANAGEMENT_URL,
                                activity.getId(),
                                "Nueva jornada de salud"
                        )
                                .cookie(authCookie, csrfCookie)
                                .param("_csrf", csrfToken)
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(MANAGEMENT_URL));

        assertThat(postService.getMyPosts(OWNER_EMAIL))
                .singleElement()
                .satisfies(publication -> {

                    assertThat(publication.title())
                            .isEqualTo("Nueva jornada de salud");

                    assertThat(publication.activityId())
                            .isEqualTo(activity.getId());

                    assertThat(publication.highlighted())
                            .isFalse();
                });
    }

    @Test
    @WithMockUser(
            username = OWNER_EMAIL,
            roles = "ORGANIZATION"
    )
    void shouldRejectCreationWithoutCsrfToken()
            throws Exception {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        mockMvc.perform(
                        publicationRequest(
                                MANAGEMENT_URL,
                                activity.getId(),
                                "Jornada comunitaria"
                        )
                )
                .andExpect(status().isForbidden());

        assertThat(postRepository.count()).isZero();
    }

    @Test
    void shouldRejectActivityFromAnotherOrganization() {

        Activity foreignActivity = createActivity(
                other,
                now().plusDays(2)
        );

        assertThatThrownBy(() -> postService.create(
                OWNER_EMAIL,
                command(
                        foreignActivity.getId(),
                        "Publicación no autorizada"
                )
        )).isInstanceOf(
                InvalidOrganizationPostException.class
        );

        assertThat(postRepository.count()).isZero();
    }

    @Test
    void shouldRejectForeignActivityAtDatabaseLevel() {

        Activity foreignActivity = createActivity(
                other,
                now().plusDays(2)
        );

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO organization_post (
                    id,
                    organization_id,
                    activity_id,
                    category,
                    title,
                    body,
                    commune,
                    highlighted,
                    published_at,
                    expires_at,
                    version
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID(),
                owner.getId(),
                foreignActivity.getId(),
                "VACUNACION_SALUD",
                "Publicación inválida",
                "Contenido de prueba",
                "Temuco",
                false,
                now(),
                foreignActivity.getStartsAt().minusHours(2),
                0L
        )).isInstanceOf(
                DataIntegrityViolationException.class
        );

        assertThat(postRepository.count()).isZero();
    }

    @Test
    void shouldRejectPublicationWhenTwoHoursRemain() {

        OffsetDateTime currentTime = now();

        Activity activity = createActivity(
                owner,
                currentTime.plusHours(2)
        );

        OrganizationProfile profile = profileRepository
                .findById(owner.getId())
                .orElseThrow();

        assertThatThrownBy(() -> new OrganizationPost(
                profile,
                activity,
                OrganizationPostCategory.VACUNACION_SALUD,
                "Publicación fuera de plazo",
                "Contenido de prueba",
                "Temuco",
                currentTime
        )).isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> postService.create(
                OWNER_EMAIL,
                command(
                        activity.getId(),
                        "Publicación fuera de plazo"
                )
        )).isInstanceOf(
                InvalidOrganizationPostException.class
        );

        assertThat(postRepository.count()).isZero();
    }

    @Test
    void shouldRejectProhibitedFinancialContent() {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        assertThatThrownBy(() -> postService.create(
                OWNER_EMAIL,
                command(
                        activity.getId(),
                        "Préstamos de dinero"
                )
        )).isInstanceOf(
                InvalidOrganizationPostException.class
        );

        assertThat(postRepository.count()).isZero();
    }

    @Test
    void shouldHideExpiredAndCancelledPosts() {

        Activity visibleActivity = createActivity(
                owner,
                now().plusDays(2)
        );

        Activity expiredActivity = createActivity(
                owner,
                now().plusDays(2)
        );

        Activity cancelledActivity = createActivity(
                owner,
                now().plusDays(2)
        );

        postService.create(
                OWNER_EMAIL,
                command(visibleActivity.getId(), "Novedad vigente")
        );

        postService.create(
                OWNER_EMAIL,
                command(expiredActivity.getId(), "Novedad vencida")
        );

        postService.create(
                OWNER_EMAIL,
                command(cancelledActivity.getId(), "Novedad cancelada")
        );

        jdbcTemplate.update(
                "UPDATE activity SET starts_at = ? WHERE id = ?",
                now().plusHours(1),
                expiredActivity.getId()
        );

        jdbcTemplate.update(
                "UPDATE activity SET status = 'CANCELLED' WHERE id = ?",
                cancelledActivity.getId()
        );

        assertThat(postService.getFeed())
                .extracting(OrganizationPostView::title)
                .containsExactly("Novedad vigente");
    }

    @Test
    @WithMockUser(
            username = OWNER_EMAIL,
            roles = "ORGANIZATION"
    )
    void shouldAllowOwnerToEditAndWithdrawPost()
            throws Exception {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        UUID postId = postService.create(
                OWNER_EMAIL,
                command(activity.getId(), "Título original")
        );

        String editUrl = MANAGEMENT_URL + "/" + postId + "/editar";
        String withdrawUrl = MANAGEMENT_URL + "/" + postId + "/retirar";

        String managementHtml = mockMvc.perform(
                        get(MANAGEMENT_URL)
                )
                .andExpect(status().isOk())
                .andExpect(content().string(
                        containsString("Título original")
                ))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertPostFormHasCsrf(managementHtml, "/logout");
        assertPostFormHasCsrf(managementHtml, withdrawUrl);

        String editHtml = mockMvc.perform(get(editUrl))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertPostFormHasCsrf(editHtml, editUrl);

        mockMvc.perform(
                        publicationRequest(
                                editUrl,
                                activity.getId(),
                                "Título actualizado"
                        ).with(csrf())
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(MANAGEMENT_URL));

        assertThat(postService.getMyPost(
                OWNER_EMAIL,
                postId
        ).title()).isEqualTo("Título actualizado");

        mockMvc.perform(
                        post(withdrawUrl).with(csrf())
                )
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(MANAGEMENT_URL));

        assertThat(postRepository.findById(postId))
                .isEmpty();
    }

    @Test
    @WithMockUser(
            username = OTHER_EMAIL,
            roles = "ORGANIZATION"
    )
    void shouldPreventAnotherOrganizationFromEditingOrWithdrawingPost()
            throws Exception {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        UUID postId = postService.create(
                OWNER_EMAIL,
                command(activity.getId(), "Novedad protegida")
        );

        mockMvc.perform(
                        get(MANAGEMENT_URL + "/" + postId + "/editar")
                )
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        post(MANAGEMENT_URL + "/" + postId + "/retirar")
                                .with(csrf())
                )
                .andExpect(status().isNotFound());

        assertThat(postRepository.findById(postId))
                .isPresent();

        assertThat(postService.getMyPost(
                OWNER_EMAIL,
                postId
        ).title()).isEqualTo("Novedad protegida");
    }

    @Test
    void shouldHidePostsAfterOrganizationVerificationRevocation() {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        UUID postId = postService.create(
                OWNER_EMAIL,
                command(activity.getId(), "Novedad de organización")
        );

        assertThat(postService.getFeed())
                .hasSize(1);

        int cancelledActivities = verificationService.revokeOrganization(
                owner.getId(),
                ADMIN_EMAIL,
                "Incumplimiento de las normas"
        );

        assertThat(cancelledActivities).isEqualTo(1);

        assertThat(activityRepository.findById(activity.getId())
                .orElseThrow()
                .getStatus())
                .isEqualTo(ActivityStatus.CANCELLED);

        assertThat(postService.getFeed()).isEmpty();

        assertThat(postRepository.findById(postId))
                .isPresent();

        assertThat(postService.canPublish(OWNER_EMAIL))
                .isFalse();

        assertThatThrownBy(() -> postService.create(
                OWNER_EMAIL,
                command(activity.getId(), "Nueva publicación")
        )).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void shouldRefreshExpirationWhenActivityIsRescheduled() {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        UUID postId = postService.create(
                OWNER_EMAIL,
                command(activity.getId(), "Actividad reprogramada")
        );

        OffsetDateTime newStart = now().plusDays(4);
        OffsetDateTime expectedExpiration = newStart.minusHours(2);

        jdbcTemplate.update(
                "UPDATE activity SET starts_at = ? WHERE id = ?",
                newStart,
                activity.getId()
        );

        postService.refreshExpirationForActivity(
                activity.getId()
        );

        OffsetDateTime storedExpiration = jdbcTemplate.queryForObject(
                "SELECT expires_at FROM organization_post WHERE id = ?",
                OffsetDateTime.class,
                postId
        );

        assertThat(storedExpiration).isNotNull();

        assertThat(storedExpiration.toInstant())
                .isEqualTo(expectedExpiration.toInstant());

        assertThat(postService.getMyPost(
                OWNER_EMAIL,
                postId
        ).expiresAt().toInstant())
                .isEqualTo(expectedExpiration.toInstant());
    }

    @Test
    void shouldRejectPostWithoutActivity() {

        assertThatThrownBy(() ->
                postService.create(OWNER_EMAIL, command(null, "Jornada comunitaria"))
        ).isInstanceOf(InvalidOrganizationPostException.class);

        assertThat(postRepository.count()).isZero();
    }

    @Test
    void shouldRejectPostForCancelledActivity() {

        Activity activity = createActivity(owner, now().plusDays(2));

        jdbcTemplate.update(
                "UPDATE activity SET status = 'CANCELLED' WHERE id = ?",
                activity.getId()
        );

        assertThatThrownBy(() ->
                postService.create(
                        OWNER_EMAIL,
                        command(activity.getId(), "Jornada comunitaria")
                )
        ).isInstanceOf(InvalidOrganizationPostException.class);

        assertThat(postRepository.count()).isZero();
    }

    @Test
    void shouldRejectEditionAfterExpiration() {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        UUID postId = postService.create(
                OWNER_EMAIL,
                command(activity.getId(), "Título original")
        );

        jdbcTemplate.update(
                "UPDATE activity SET starts_at = ? WHERE id = ?",
                now().plusHours(1),
                activity.getId()
        );

        assertThatThrownBy(() ->
                postService.update(
                        OWNER_EMAIL,
                        postId,
                        command(activity.getId(), "Título modificado")
                )
        ).isInstanceOf(InvalidOrganizationPostException.class);

        assertThat(
                postService.getMyPost(OWNER_EMAIL, postId).title()
        ).isEqualTo("Título original");
    }

    @Test
    void shouldRejectChangingAssociatedActivity() {

        Activity originalActivity = createActivity(
                owner,
                now().plusDays(2)
        );

        Activity anotherActivity = createActivity(
                owner,
                now().plusDays(3)
        );

        UUID postId = postService.create(
                OWNER_EMAIL,
                command(originalActivity.getId(), "Título original")
        );

        assertThatThrownBy(() ->
                postService.update(
                        OWNER_EMAIL,
                        postId,
                        command(anotherActivity.getId(), "Título modificado")
                )
        ).isInstanceOf(InvalidOrganizationPostException.class);

        assertThat(
                postService.getMyPost(OWNER_EMAIL, postId).activityId()
        ).isEqualTo(originalActivity.getId());
    }

    @Test
    void shouldRejectProhibitedContentInAssociatedActivity() {

        Activity activity = createActivity(
                owner,
                now().plusDays(2)
        );

        jdbcTemplate.update(
                "UPDATE activity SET title = ? WHERE id = ?",
                "Préstamos de dinero",
                activity.getId()
        );

        assertThatThrownBy(() ->
                postService.create(
                        OWNER_EMAIL,
                        command(activity.getId(), "Información comunitaria")
                )
        ).isInstanceOf(InvalidOrganizationPostException.class);

        assertThat(postRepository.count()).isZero();
    }

    private Account createVerifiedOrganization(
            String email,
            String legalName,
            String rut,
            String passwordHash) {

        Account account = Account.pendingOrganization(
                email,
                passwordHash,
                now()
        );

        account.applyOrganizationDecision(
                ReviewDecision.APPROVE
        );

        accountRepository.saveAndFlush(account);

        OrganizationProfile profile = new OrganizationProfile(
                account.getId(),
                legalName,
                rut,
                email,
                "Salud",
                "Responsable de prueba",
                OrganizationVerificationState.VERIFIED
        );

        profileRepository.saveAndFlush(profile);

        return account;
    }

    private Activity createActivity(
            Account creator,
            OffsetDateTime startsAt) {

        Activity activity = new Activity(
                creator,
                "Actividad comunitaria",
                "Socialización",
                "Actividad de prueba",
                startsAt,
                60,
                20,
                "Centro comunitario",
                Set.of(),
                now()
        );

        return activityRepository.saveAndFlush(activity);
    }

    private OrganizationPostCommand command(
            UUID activityId,
            String title) {

        return new OrganizationPostCommand(
                activityId,
                OrganizationPostCategory.VACUNACION_SALUD,
                title,
                "Información para la comunidad",
                "Temuco"
        );
    }

    private MockHttpServletRequestBuilder publicationRequest(
            String url,
            UUID activityId,
            String title) {

        return post(url)
                .param("activityId", activityId.toString())
                .param("category", "VACUNACION_SALUD")
                .param("title", title)
                .param("body", "Información para la comunidad")
                .param("commune", "Temuco");
    }

    private String extractCsrfToken(String html) {

        Pattern pattern = Pattern.compile(
                "name\\s*=\\s*\"_csrf\"\\s+value\\s*=\\s*\"([^\"]+)\""
        );

        Matcher matcher = pattern.matcher(html);

        assertThat(matcher.find())
                .as("El formulario debe incluir un token CSRF")
                .isTrue();

        return matcher.group(1);
    }

    private void assertPostFormHasCsrf(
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

        assertThat(extractCsrfToken(matcher.group(1)))
                .isNotBlank();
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

        jdbcTemplate.update(
                """
                DELETE FROM account
                WHERE email_normalized IN (?, ?, ?)
                """,
                OWNER_EMAIL,
                OTHER_EMAIL,
                ADMIN_EMAIL
        );
    }
}
