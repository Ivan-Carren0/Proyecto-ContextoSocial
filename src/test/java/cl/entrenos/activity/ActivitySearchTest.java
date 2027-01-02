package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.LocationCoordinates;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCoordinates;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityOrganizerProjection;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.ActivityView;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:entrenos-activity-search-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ActivitySearchTest {

    private static final ZoneId SANTIAGO = ZoneId.of("America/Santiago");

    @Autowired private AccountRepository accountRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private OrganizationProfileRepository organizationProfileRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private MockMvc mockMvc;
    @Autowired private Clock clock;
    @Autowired private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    @AfterEach
    void clearData() {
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
    void flywayAppliesV1ThroughV21AndCreatesOptionalStructuredActivityLocation() {
        List<String> versions = jdbcTemplate.queryForList("""
                select version from flyway_schema_history
                where success = true and version is not null order by installed_rank
                """, String.class);

        assertThat(versions).containsExactly(
                "1", "2", "3", "4", "5", "6", "7", "8",
                "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.columns
                where lower(table_name) = 'activity'
                  and lower(column_name) in ('commune', 'location_latitude', 'location_longitude')
                """, Integer.class)).isEqualTo(3);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.table_constraints
                where lower(table_name) = 'activity' and lower(constraint_name) in
                  ('ck_activity_location_coordinate_pair', 'ck_activity_location_coordinate_ranges')
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.indexes
                where lower(index_name) in ('ix_activity_status_starts_at', 'ix_activity_commune_starts_at')
                """, Integer.class)).isEqualTo(2);
    }

    @Test
    void anonymousVisitorsCanSearchAndThePageRendersAllFiltersWithoutPrices() throws Exception {
        Activity activity = saveActivity("Encuentro de conversación", "Socialización", "Temuco",
                LocalDate.now(clock.withZone(SANTIAGO)), null, null);

        mockMvc.perform(get("/actividades"))
                .andExpect(status().isOk())
                .andExpect(view().name("activity/search"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Buscar por texto")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Todas")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Hoy")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Esta semana")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Cercanía (km)")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Organizador de prueba")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("creador-"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Precio"))))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")));
    }

    @Test
    void allDateFilterWithoutDateBoundsReturnsAllPublishedResultsAndAccurateCount() throws Exception {
        Account creator = saveCreator();
        for (int index = 1; index <= 21; index++) {
            saveActivityForCreator(creator, "Actividad Todas " + index);
        }

        var result = mockMvc.perform(get("/actividades").param("date", "all"))
                .andExpect(status().isOk())
                .andReturn();

        Page<?> activities = (Page<?>) result.getModelAndView().getModel().get("results");
        assertThat(activities.getContent()).hasSize(20);
        assertThat(activities.getTotalElements()).isEqualTo(21);
        assertThat(activities.getTotalPages()).isEqualTo(2);

        Page<Activity> firstDatabasePage = activityRepository.searchPublished(
                null, null, null, null, null, null, null, null, PageRequest.of(0, 1));
        assertThat(firstDatabasePage.getContent()).hasSize(1);
        assertThat(firstDatabasePage.getTotalElements()).isEqualTo(21);
    }

    @Test
    void anonymousVisitorCanLoadLocationScriptButProtectedPagesAndApiWritesRemainProtected() throws Exception {
        mockMvc.perform(get("/js/location-preference.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("navigator.geolocation")));

        mockMvc.perform(get("/actividades/crear"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/actividades/guardadas"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/api/mi/inscripciones"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("AUTHENTICATION_REQUIRED")));

        Account person = saveActivePerson("csrf-static-script@ejemplo.cl");
        mockMvc.perform(post("/api/mi/inscripciones/recordatorios/vistos")
                        .with(user(person.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/mi/inscripciones/recordatorios/vistos")
                        .with(user(person.getEmailNormalized()).roles("PERSON")).with(csrf()))
                .andExpect(status().isOk());
    }

    @Test
    void cardShowsSantiagoLocalTimeWhenUtcStorageCrossesToTheNextDate() throws Exception {
        Account creator = saveCreator();
        LocalDate localDate = LocalDate.now(clock.withZone(SANTIAGO)).plusDays(2);
        OffsetDateTime expectedUtc = localDate.atTime(23, 30).atZone(SANTIAGO).toOffsetDateTime()
                .withOffsetSameInstant(ZoneOffset.UTC);
        String expectedLocalDisplay = localDate.atTime(23, 30)
                .format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));

        mockMvc.perform(post("/actividades").with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .param("title", "Actividad de fin de año")
                        .param("category", "Socialización")
                        .param("date", localDate.toString())
                        .param("time", "23:30")
                        .param("location", "Plaza")
                        .param("durationMinutes", "60")
                        .param("capacity", "10"))
                .andExpect(status().is3xxRedirection());

        Activity activity = activityRepository.findAll().getFirst();
        assertThat(activity.getStartsAt()).isEqualTo(expectedUtc);
        assertThat(activity.getStartsAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDate())
                .isEqualTo(localDate.plusDays(1));

        mockMvc.perform(get("/actividades"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(expectedLocalDisplay)))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(expectedUtc.format(
                                DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))))));
    }

    @Test
    void textDateCategoryAndCommuneFiltersCombineAndBlankTextIsIgnored() throws Exception {
        LocalDate today = LocalDate.now(clock.withZone(SANTIAGO));
        Activity matching = saveActivity("Caminata tranquila", "Actividad física y bienestar", "Temuco",
                today, null, null);
        saveActivity("Caminata tranquila", "Actividad física y bienestar", "Villarrica", today, null, null);
        saveActivity("Caminata tranquila", "Cultura y aprendizaje", "Temuco", today, null, null);
        saveActivity("Caminata tranquila", "Actividad física y bienestar", "Temuco", today.plusDays(2), null, null);

        var combinedSearch = mockMvc.perform(get("/actividades")
                        .param("q", "  CAMINATA  ")
                        .param("category", "Actividad física y bienestar")
                        .param("date", "today")
                        .param("commune", "Temuco"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(matching.getTitle())))
                .andReturn();
        assertThat((Page<?>) combinedSearch.getModelAndView().getModel().get("results")).hasSize(1);

        mockMvc.perform(get("/actividades").param("q", "   "))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Caminata tranquila")));
    }

    @Test
    void todayAndWeekFiltersUseChileDateBoundariesAndExcludeCancelledActivities() throws Exception {
        LocalDate today = LocalDate.now(clock.withZone(SANTIAGO));
        Activity todayActivity = saveActivity("Actividad de hoy", "Socialización", null,
                today, null, null);
        Activity tomorrowActivity = saveActivity("Actividad de mañana", "Socialización", null,
                today.plusDays(1), null, null);
        Activity cancelled = saveActivity("Actividad cancelada", "Socialización", null,
                today.plusDays(2), null, null);
        cancelled.cancelForOrganizationRevocation(OffsetDateTime.now(clock));
        activityRepository.saveAndFlush(cancelled);

        mockMvc.perform(get("/actividades").param("date", "today"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(todayActivity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(tomorrowActivity.getTitle()))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(cancelled.getTitle()))));

        LocalDate monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        Activity mondayActivity = saveActivity("Actividad del lunes", "Socialización", null,
                monday, null, null);
        Activity nextMonday = saveActivity("Actividad del lunes siguiente", "Socialización", null,
                monday.plusWeeks(1), null, null);

        mockMvc.perform(get("/actividades").param("date", "week"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(mondayActivity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(nextMonday.getTitle()))));
    }

    @Test
    void nearbyFilterUsesOnlyTheViewingPersonsLocationAndNeverRendersCoordinates() throws Exception {
        Account viewer = saveActivePersonWithLocation("persona@ejemplo.cl", "-38.7359", "-72.5904");
        Activity nearby = saveActivity("Actividad cercana", "Socialización", "Temuco", LocalDate.now(SANTIAGO),
                new BigDecimal("-38.7360"), new BigDecimal("-72.5904"));
        saveActivity("Actividad distante", "Socialización", "Temuco", LocalDate.now(SANTIAGO),
                new BigDecimal("-33.4489"), new BigDecimal("-70.6693"));

        mockMvc.perform(get("/actividades").with(user(viewer.getEmailNormalized()).roles("PERSON"))
                        .param("nearKm", "1"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(nearby.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Actividad distante"))))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Distancia aproximada")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7359"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-72.5904"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7360"))));
    }

    @Test
    void proximityIsSkippedWhenTheViewerOrActivityHasNoCoordinateData() throws Exception {
        Account viewerWithoutLocation = saveActivePerson("sin-ubicacion@ejemplo.cl");
        Activity withoutActivityCoordinates = saveActivity("Lugar sin coordenadas", "Socialización", null,
                LocalDate.now(SANTIAGO), null, null);

        mockMvc.perform(get("/actividades").with(user(viewerWithoutLocation.getEmailNormalized()).roles("PERSON"))
                        .param("nearKm", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("no hay una ubicación aproximada activa")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(withoutActivityCoordinates.getTitle())));

        Account viewerWithLocation = saveActivePersonWithLocation("con-ubicacion@ejemplo.cl", "-38.7359", "-72.5904");
        mockMvc.perform(get("/actividades").with(user(viewerWithLocation.getEmailNormalized()).roles("PERSON"))
                        .param("nearKm", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(withoutActivityCoordinates.getTitle()))));
    }

    @Test
    void cardsShowDistanceForAnActiveLocatedViewerWithoutNearFilter() throws Exception {
        Account viewer = saveActivePersonWithLocation("persona-con-ubicacion@ejemplo.cl", "-38.7359", "-72.5904");
        Activity activity = saveActivity("Actividad con distancia visible", "Socialización", "Temuco",
                LocalDate.now(SANTIAGO), new BigDecimal("-38.7360"), new BigDecimal("-72.5904"));

        mockMvc.perform(get("/actividades").with(user(viewer.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Organizador de prueba")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Distancia aproximada")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7359"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-72.5904"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("persona-con-ubicacion@ejemplo.cl"))));
    }

    @Test
    void organizationCardUsesItsLegalNameWithoutExposingRegistrationDetails() throws Exception {
        Account organization = saveActiveOrganization("organizacion-privada@ejemplo.cl");
        Activity activity = activityRepository.saveAndFlush(new Activity(organization,
                "Actividad de organización", "Socialización", null, at(LocalDate.now(SANTIAGO), LocalTime.NOON),
                60, 10, "Sede comunitaria", Set.of(), OffsetDateTime.now(clock)));

        mockMvc.perform(get("/actividades"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Colectivo Plaza")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("organizacion-privada@ejemplo.cl"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("contacto-reservado@ejemplo.cl"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Responsable Reservado"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("12345678-5"))));
    }

    @Test
    void publicActivityDetailShowsPersistedFieldsAndMatchesTheSearchCardProjection() throws Exception {
        Account creator = saveCreatorWithPrivateSupportNeeds();
        LocalDate localDate = LocalDate.now(clock.withZone(SANTIAGO)).plusDays(2);
        Activity activity = activityRepository.saveAndFlush(new Activity(creator,
                "Taller de huerta comunitaria", "Cultura y aprendizaje", "Aprenderemos a cultivar en comunidad.",
                at(localDate, LocalTime.of(18, 15)), 90, 14, "Biblioteca del barrio",
                Set.of("Acceso sin escalones", "Baño accesible"), OffsetDateTime.now(clock), "Temuco", null));

        var detailResult = mockMvc.perform(get("/actividades/{activityId}", activity.getId()))
                .andExpect(status().isOk())
                .andExpect(view().name("activity/detail"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Organizador de prueba")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Biblioteca del barrio")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Temuco")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Cultura y aprendizaje")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("90 minutos")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("14")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Aprenderemos a cultivar en comunidad.")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Acceso sin escalones")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Baño accesible")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Necesidad de apoyo reservada"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(creator.getEmailNormalized()))))
                .andReturn();
        var searchResult = mockMvc.perform(get("/actividades").param("q", activity.getTitle()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "href=\"/actividades/" + activity.getId() + "\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Necesidad de apoyo reservada"))))
                .andReturn();

        ActivityView detailView = (ActivityView) detailResult.getModelAndView().getModel().get("activity");
        Page<?> cards = (Page<?>) searchResult.getModelAndView().getModel().get("results");
        assertThat(cards).hasSize(1);
        assertThat(detailView).isEqualTo(cards.getContent().getFirst());
    }

    @Test
    void activityDetailUsesSantiagoTimeWhenUtcStorageFallsOnAnotherDate() throws Exception {
        Account creator = saveCreator();
        LocalDate localDate = LocalDate.now(clock.withZone(SANTIAGO)).plusDays(2);
        OffsetDateTime expectedUtc = localDate.atTime(23, 30).atZone(SANTIAGO).toOffsetDateTime()
                .withOffsetSameInstant(ZoneOffset.UTC);
        Activity activity = activityRepository.saveAndFlush(new Activity(creator, "Actividad nocturna",
                "Socialización", null, expectedUtc, 60, 10, "Plaza", Set.of(), OffsetDateTime.now(clock)));
        String expectedLocalDisplay = localDate.atTime(23, 30)
                .format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));

        mockMvc.perform(get("/actividades/{activityId}", activity.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(expectedLocalDisplay)))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(
                        expectedUtc.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))))));
        assertThat(activity.getStartsAt()).isEqualTo(expectedUtc);
        assertThat(expectedUtc.toLocalDate()).isEqualTo(localDate.plusDays(1));
    }

    @Test
    void activityDetailIsNotFoundForMissingOrNonPublishedActivities() throws Exception {
        mockMvc.perform(get("/actividades/not-a-uuid"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/actividades/not-a-uuid")
                        .with(user("persona-detalle-invalido@ejemplo.cl").roles("PERSON")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/actividades/{activityId}", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        Activity cancelled = activityRepository.saveAndFlush(new Activity(saveCreator(), "Actividad cancelada",
                "Socialización", null, at(LocalDate.now(SANTIAGO).plusDays(2), LocalTime.NOON), 60, 10,
                "Sede", Set.of(), OffsetDateTime.now(clock)));
        assertThat(cancelled.cancelForOrganizationRevocation(OffsetDateTime.now(clock))).isTrue();
        activityRepository.saveAndFlush(cancelled);

        mockMvc.perform(get("/actividades/{activityId}", cancelled.getId()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/actividades/crear"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/actividades/guardadas"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void organizationDetailShowsOnlyItsLegalNameAndNeverItsRegistrationDetails() throws Exception {
        Account organization = saveActiveOrganization("organizacion-detalle-privado@ejemplo.cl", "Colectivo Plaza",
                "12345678-5");
        Activity activity = activityRepository.saveAndFlush(new Activity(organization, "Actividad de organización",
                "Participación comunitaria y voluntariado", "Encuentro abierto.",
                at(LocalDate.now(SANTIAGO).plusDays(2), LocalTime.NOON), 60, 20, "Sede comunitaria", Set.of(),
                OffsetDateTime.now(clock)));

        mockMvc.perform(get("/actividades/{activityId}", activity.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Colectivo Plaza")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("organizacion-detalle-privado@ejemplo.cl"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("contacto-reservado@ejemplo.cl"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Responsable Reservado"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("12345678-5"))));
    }

    @Test
    void activityDetailShowsDistanceOnlyForLocatedPersonalViewerAndLocatedActivity() throws Exception {
        Account viewer = saveActivePersonWithLocation("persona-detalle-con-ubicacion@ejemplo.cl",
                "-38.7359", "-72.5904");
        Activity locatedActivity = activityRepository.saveAndFlush(new Activity(saveCreator(), "Lugar con distancia",
                "Socialización", null, at(LocalDate.now(SANTIAGO).plusDays(2), LocalTime.NOON), 60, 10,
                "Plaza", Set.of(), OffsetDateTime.now(clock), null,
                new ActivityCoordinates(new BigDecimal("-38.7360"), new BigDecimal("-72.5904"))));
        Activity activityWithoutCoordinates = activityRepository.saveAndFlush(new Activity(saveCreator(),
                "Lugar sin coordenadas", "Socialización", null,
                at(LocalDate.now(SANTIAGO).plusDays(3), LocalTime.NOON), 60, 10,
                "Biblioteca", Set.of(), OffsetDateTime.now(clock)));

        mockMvc.perform(get("/actividades/{activityId}", locatedActivity.getId())
                        .with(user(viewer.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Distancia aproximada")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7359"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-72.5904"))));
        mockMvc.perform(get("/actividades/{activityId}", locatedActivity.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Distancia aproximada"))));

        Account viewerWithoutLocation = saveActivePerson("persona-detalle-sin-ubicacion@ejemplo.cl");
        mockMvc.perform(get("/actividades/{activityId}", activityWithoutCoordinates.getId())
                        .with(user(viewerWithoutLocation.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Distancia aproximada"))));

        Account viewerForActivityWithoutCoordinates = saveActivePersonWithLocation(
                "persona-detalle-actividad-sin-coordenadas@ejemplo.cl", "-38.7359", "-72.5904");
        mockMvc.perform(get("/actividades/{activityId}", activityWithoutCoordinates.getId())
                        .with(user(viewerForActivityWithoutCoordinates.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Distancia aproximada"))));
    }

    @Test
    void organizerNamesUseOneQueryForSingleAndMixedActivityPage() {
        List<Activity> activities = List.of(
                saveActivityForCreator(saveCreator(), "Actividad persona 1"),
                saveActivityForCreator(saveCreator(), "Actividad persona 2"),
                saveActivityForCreator(saveActiveOrganization("organizacion-1@ejemplo.cl", "Colectivo Plaza",
                        "12345678-5"),
                        "Actividad organización 1"),
                saveActivityForCreator(saveActiveOrganization("organizacion-2@ejemplo.cl", "Colectivo Sur",
                        "87654321-0"),
                        "Actividad organización 2"));
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean statisticsWereEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);

        try {
            statistics.clear();
            List<ActivityOrganizerProjection> oneOrganizer = activityRepository.findPublicOrganizerNames(
                    List.of(activities.getFirst().getId()));
            long singleActivityQueryCount = statistics.getPrepareStatementCount();

            statistics.clear();
            List<ActivityOrganizerProjection> mixedPageOrganizers = activityRepository.findPublicOrganizerNames(
                    activities.stream().map(Activity::getId).toList());
            long mixedPageQueryCount = statistics.getPrepareStatementCount();

            assertThat(singleActivityQueryCount).isEqualTo(1);
            assertThat(mixedPageQueryCount).isEqualTo(1);
            assertThat(oneOrganizer).extracting(ActivityOrganizerProjection::getOrganizerName)
                    .containsExactly("Organizador de prueba");
            assertThat(mixedPageOrganizers).extracting(ActivityOrganizerProjection::getOrganizerName)
                    .containsExactlyInAnyOrder("Organizador de prueba", "Organizador de prueba",
                            "Colectivo Plaza", "Colectivo Sur");
        } finally {
            statistics.setStatisticsEnabled(statisticsWereEnabled);
        }
    }

    @Test
    void cardsOmitDistanceForViewersWithoutLocationAndActivitiesWithoutCoordinates() throws Exception {
        Account viewerWithoutLocation = saveActivePerson("persona-sin-ubicacion@ejemplo.cl");
        Activity locatedActivity = saveActivity("Actividad para visitante sin ubicación", "Socialización", "Temuco",
                LocalDate.now(SANTIAGO), new BigDecimal("-38.7360"), new BigDecimal("-72.5904"));

        mockMvc.perform(get("/actividades").with(user(viewerWithoutLocation.getEmailNormalized()).roles("PERSON"))
                        .param("q", locatedActivity.getTitle()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(locatedActivity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Distancia aproximada"))));

        Account viewerWithLocation = saveActivePersonWithLocation("persona-con-ubicacion-sin-distancia@ejemplo.cl",
                "-38.7359", "-72.5904");
        Activity activityWithoutCoordinates = saveActivity("Actividad sin coordenadas", "Socialización", "Temuco",
                LocalDate.now(SANTIAGO), null, null);

        mockMvc.perform(get("/actividades").with(user(viewerWithLocation.getEmailNormalized()).roles("PERSON"))
                        .param("q", activityWithoutCoordinates.getTitle()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activityWithoutCoordinates.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Distancia aproximada"))));
    }

    @Test
    void organizationsAndAdministratorsCanSearchWithoutUsingPersonalCoordinates() throws Exception {
        Account viewer = saveActivePersonWithLocation("persona-privada@ejemplo.cl", "-38.7359", "-72.5904");
        Activity activity = saveActivity("Actividad pública", "Socialización", "Temuco", LocalDate.now(SANTIAGO),
                new BigDecimal("-38.7360"), new BigDecimal("-72.5904"));

        mockMvc.perform(get("/actividades").with(user("organizacion@ejemplo.cl").roles("ORGANIZATION"))
                        .param("nearKm", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("class=\"text-size-standard\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-38.7359"))));
        mockMvc.perform(get("/actividades").with(user("admin@ejemplo.cl").roles("ADMIN"))
                        .param("nearKm", "5"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(activity.getTitle())))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("-72.5904"))));
        assertThat(accountRepository.findById(viewer.getId())).isPresent();
    }

    @Test
    void invalidSearchOptionsAreReportedAndUnknownCommuneCannotBeUsedToSearch() throws Exception {
        mockMvc.perform(get("/actividades").param("date", "month"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("filters", "date"));
        mockMvc.perform(get("/actividades").param("commune", "Comuna inventada"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("filters", "commune"));
        mockMvc.perform(get("/actividades").param("nearKm", "-1"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("filters", "nearKm"));
    }

    @Test
    void activityCreationPersistsOptionalCommuneAndValidatedCoordinates() throws Exception {
        Account creator = saveActivePerson("creadora@ejemplo.cl");
        LocalDate date = LocalDate.now(SANTIAGO).plusDays(2);

        mockMvc.perform(post("/actividades").with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .param("title", "Actividad con ubicación")
                        .param("category", "Socialización")
                        .param("date", date.toString())
                        .param("time", "11:00")
                        .param("location", "Plaza")
                        .param("commune", "Temuco")
                        .param("locationLatitude", "-38.73594")
                        .param("locationLongitude", "-72.59044")
                        .param("durationMinutes", "60")
                        .param("capacity", "10"))
                .andExpect(status().is3xxRedirection());

        Activity saved = activityRepository.findAll().getFirst();
        assertThat(saved.getCommune()).isEqualTo("Temuco");
        assertThat(saved.getLocationLatitude()).isEqualByComparingTo("-38.7359");
        assertThat(saved.getLocationLongitude()).isEqualByComparingTo("-72.5904");
    }

    @Test
    void activityCreationRejectsPartialOutOfRangeAndUnconfiguredLocationData() throws Exception {
        Account creator = saveActivePerson("creadora@ejemplo.cl");
        LocalDate date = LocalDate.now(SANTIAGO).plusDays(2);

        mockMvc.perform(post("/actividades").with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .param("title", "Actividad parcial").param("category", "Socialización")
                        .param("date", date.toString()).param("time", "11:00").param("location", "Plaza")
                        .param("locationLatitude", "-38.7").param("durationMinutes", "60").param("capacity", "10"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "locationLongitude"));
        mockMvc.perform(post("/actividades").with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .param("title", "Actividad fuera de rango").param("category", "Socialización")
                        .param("date", date.toString()).param("time", "11:00").param("location", "Plaza")
                        .param("locationLatitude", "-91").param("locationLongitude", "-72.5")
                        .param("durationMinutes", "60").param("capacity", "10"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "locationLatitude"));
        mockMvc.perform(post("/actividades").with(user(creator.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .param("title", "Actividad comuna inválida").param("category", "Socialización")
                        .param("date", date.toString()).param("time", "11:00").param("location", "Plaza")
                        .param("commune", "Comuna inventada").param("durationMinutes", "60").param("capacity", "10"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "commune"));
        assertThat(activityRepository.count()).isZero();
    }

    @Test
    void searchResultPaginationIsBoundedAndOrderIsStable() throws Exception {
        LocalDate date = LocalDate.now(SANTIAGO).plusDays(1);
        for (int index = 0; index < 22; index++) {
            activityRepository.saveAndFlush(new Activity(saveCreator(), "Paginada " + index, "Socialización", null,
                    at(date, LocalTime.NOON), 60, 10, "Sede", Set.of(), OffsetDateTime.now(clock)));
        }

        mockMvc.perform(get("/actividades"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Siguiente")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Página 1 de 2")));
        mockMvc.perform(get("/actividades").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Página 2 de 2")));
    }

    private Account saveActivePerson(String email) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        Account account = Account.pendingPerson(email, passwordEncoder.encode("clave-segura-prueba"), now);
        account.applyAdminDecision(ReviewDecision.APPROVE, now);
        account.markEmailVerified(now);
        return accountRepository.saveAndFlush(account);
    }

    private Account saveActivePersonWithLocation(String email, String latitude, String longitude) {
        Account account = saveActivePerson(email);
        PersonProfile profile = new PersonProfile("Persona de prueba", 1980, null, "Temuco", Set.of());
        account.attachPersonProfile(profile);
        profile.updateLocationPreference(true, new LocationCoordinates(new BigDecimal(latitude), new BigDecimal(longitude)));
        return accountRepository.saveAndFlush(account);
    }

    private Account saveCreator() {
        Account creator = saveActivePerson("creador-" + java.util.UUID.randomUUID() + "@ejemplo.cl");
        creator.attachPersonProfile(new PersonProfile("Organizador de prueba", 1980, null, "Temuco", Set.of()));
        return accountRepository.saveAndFlush(creator);
    }

    private Account saveCreatorWithPrivateSupportNeeds() {
        Account creator = saveActivePerson("creador-privado-" + UUID.randomUUID() + "@ejemplo.cl");
        creator.attachPersonProfile(new PersonProfile("Organizador de prueba", 1980, null, "Temuco", Set.of(),
                cl.entrenos.account.domain.TextSize.STANDARD, "Necesidad de apoyo reservada"));
        return accountRepository.saveAndFlush(creator);
    }

    private Account saveActiveOrganization(String email) {
        return saveActiveOrganization(email, "Colectivo Plaza");
    }

    private Account saveActiveOrganization(String email, String legalName) {
        return saveActiveOrganization(email, legalName, "12345678-5");
    }

    private Account saveActiveOrganization(String email, String legalName, String rutNormalized) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        Account organization = Account.pendingOrganization(email,
                passwordEncoder.encode("clave-segura-prueba"), now);
        organization.applyOrganizationDecision(cl.entrenos.account.domain.ReviewDecision.APPROVE);
        Account saved = accountRepository.saveAndFlush(organization);
        organizationProfileRepository.saveAndFlush(new OrganizationProfile(saved.getId(), legalName,
                rutNormalized, "contacto-reservado@ejemplo.cl", "Organización comunitaria",
                "Responsable Reservado", OrganizationVerificationState.VERIFIED));
        return saved;
    }

    private Activity saveActivityForCreator(Account creator, String title) {
        return activityRepository.saveAndFlush(new Activity(creator, title, "Socialización", null,
                at(LocalDate.now(SANTIAGO), LocalTime.NOON), 60, 10, "Lugar de prueba", Set.of(),
                OffsetDateTime.now(clock)));
    }

    private Activity saveActivity(String title, String category, String commune, LocalDate date,
                                  BigDecimal latitude, BigDecimal longitude) {
        ActivityCoordinates coordinates = latitude == null && longitude == null
                ? null : new ActivityCoordinates(latitude, longitude);
        return activityRepository.saveAndFlush(new Activity(saveCreator(), title, category, null,
                at(date, LocalTime.of(12, 0)), 60, 10, "Lugar de prueba", Set.of(), OffsetDateTime.now(clock),
                commune, coordinates));
    }

    private static OffsetDateTime at(LocalDate date, LocalTime time) {
        return date.atTime(time).atZone(SANTIAGO).toOffsetDateTime().withOffsetSameInstant(ZoneOffset.UTC);
    }
}
