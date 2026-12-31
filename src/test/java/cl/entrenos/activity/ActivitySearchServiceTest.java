package cl.entrenos.activity;

import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.ActivityDateFilter;
import cl.entrenos.activity.service.ActivityOptionsProperties;
import cl.entrenos.activity.service.ActivitySearchCriteria;
import cl.entrenos.activity.service.ActivitySearchService;
import cl.entrenos.activity.service.InvalidActivitySearchException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ActivitySearchServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-30T02:30:00Z"), ZoneOffset.UTC);

    @Test
    void todayFilterUsesSantiagoMidnightAndAnExclusiveNextDayBoundary() {
        ActivityRepository activityRepository = mock(ActivityRepository.class);
        ActivitySearchService service = service(activityRepository);
        when(activityRepository.searchPublished(isNull(), isNull(), isNull(), any(), any(), isNull(),
                isNull(), isNull(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        service.search(new ActivitySearchCriteria("  ", null, "today", null, null), null, 0);

        org.mockito.ArgumentCaptor<OffsetDateTime> start = org.mockito.ArgumentCaptor.forClass(OffsetDateTime.class);
        org.mockito.ArgumentCaptor<OffsetDateTime> end = org.mockito.ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(activityRepository).searchPublished(isNull(), isNull(), isNull(), start.capture(), end.capture(),
                isNull(), isNull(), isNull(), any());
        assertThat(start.getValue()).isEqualTo(OffsetDateTime.parse("2026-12-29T03:00:00Z"));
        assertThat(end.getValue()).isEqualTo(OffsetDateTime.parse("2026-12-30T03:00:00Z"));
    }

    @Test
    void weekFilterUsesMondayToTheNextMondayInSantiago() {
        ActivityRepository activityRepository = mock(ActivityRepository.class);
        ActivitySearchService service = service(activityRepository);
        when(activityRepository.searchPublished(isNull(), isNull(), isNull(), any(), any(), isNull(),
                isNull(), isNull(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        service.search(new ActivitySearchCriteria(null, null, "week", null, null), null, 0);

        org.mockito.ArgumentCaptor<OffsetDateTime> start = org.mockito.ArgumentCaptor.forClass(OffsetDateTime.class);
        org.mockito.ArgumentCaptor<OffsetDateTime> end = org.mockito.ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(activityRepository).searchPublished(isNull(), isNull(), isNull(), start.capture(), end.capture(),
                isNull(), isNull(), isNull(), any());
        assertThat(start.getValue()).isEqualTo(OffsetDateTime.parse("2026-12-28T03:00:00Z"));
        assertThat(end.getValue()).isEqualTo(OffsetDateTime.parse("2027-01-04T03:00:00Z"));
    }

    @Test
    void blankTextIsOmittedAndRequestedProximityIsNotAppliedWithoutViewerLocation() {
        ActivityRepository activityRepository = mock(ActivityRepository.class);
        ActivitySearchService service = service(activityRepository);
        when(activityRepository.searchPublished(isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        var result = service.search(new ActivitySearchCriteria("  ", null, "all", null,
                new BigDecimal("10")), null, 0);

        assertThat(result.proximityUnavailable()).isTrue();
        verify(activityRepository).searchPublished(isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), any());
    }

    @Test
    void invalidDateCategoryAndCommuneValuesAreRejected() {
        ActivitySearchService service = service(mock(ActivityRepository.class));

        assertThatThrownBy(() -> service.search(new ActivitySearchCriteria(null, null, "month", null, null), null, 0))
                .isInstanceOf(InvalidActivitySearchException.class)
                .hasMessageContaining("Todas, Hoy o Esta semana");
        assertThatThrownBy(() -> service.search(new ActivitySearchCriteria(null, "inventada", "all", null, null), null, 0))
                .isInstanceOf(InvalidActivitySearchException.class)
                .hasMessageContaining("categoría disponible");
        assertThatThrownBy(() -> service.search(new ActivitySearchCriteria(null, null, "all", "No existe", null), null, 0))
                .isInstanceOf(InvalidActivitySearchException.class)
                .hasMessageContaining("comuna disponible");
    }

    private static ActivitySearchService service(ActivityRepository activityRepository) {
        ActivityOptionsProperties activityOptions = new ActivityOptionsProperties();
        activityOptions.setCategoryOptions(List.of("Socialización", "Cultura y aprendizaje"));
        RegistrationOptionsProperties registrationOptions = new RegistrationOptionsProperties();
        registrationOptions.setCommuneOptions(List.of("Temuco", "Padre Las Casas"));
        return new ActivitySearchService(mock(AccountRepository.class), activityRepository,
                mock(OrganizationProfileRepository.class), activityOptions, registrationOptions, FIXED_CLOCK);
    }
}
