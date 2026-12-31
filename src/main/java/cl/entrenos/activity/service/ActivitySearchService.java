package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCoordinates;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.persistence.ActivityOrganizerProjection;
import cl.entrenos.activity.persistence.ActivityRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ActivitySearchService {

    public static final int PAGE_SIZE = 20;
    private static final int MAX_PAGE_INDEX = 10_000;
    private static final double EARTH_MEAN_RADIUS_KM = 6371.0088;
    private static final ZoneId PRESENTATION_ZONE = ZoneId.of("America/Santiago");

    private final AccountRepository accountRepository;
    private final ActivityRepository activityRepository;
    private final ActivityOptionsProperties activityOptions;
    private final RegistrationOptionsProperties registrationOptions;
    private final Clock clock;

    public ActivitySearchService(AccountRepository accountRepository,
                                 ActivityRepository activityRepository,
                                 ActivityOptionsProperties activityOptions,
                                 RegistrationOptionsProperties registrationOptions,
                                 Clock clock) {
        this.accountRepository = accountRepository;
        this.activityRepository = activityRepository;
        this.activityOptions = activityOptions;
        this.registrationOptions = registrationOptions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ActivitySearchResult search(ActivitySearchCriteria criteria, String authenticatedEmail, int page) {
        ActivityDateFilter dateFilter = ActivityDateFilter.fromParameter(criteria.date());
        String query = optional(criteria.q());
        String category = configuredOption(criteria.category(), activityOptions.getCategoryOptions(), "category",
                "Selecciona una categoría disponible.");
        String commune = configuredOption(criteria.commune(), registrationOptions.getCommuneOptions(), "commune",
                "Selecciona una comuna disponible.");

        if (criteria.nearKm() != null && criteria.nearKm().signum() < 0) {
            throw new InvalidActivitySearchException("nearKm", "La distancia debe ser igual o mayor que cero.");
        }

        ActivityCoordinates viewerCoordinates = viewerCoordinates(authenticatedEmail);
        boolean proximityUnavailable = criteria.nearKm() != null && viewerCoordinates == null;
        BigDecimal appliedNearKm = proximityUnavailable ? null : criteria.nearKm();
        OffsetDateTime startsFrom = null;
        OffsetDateTime startsBefore = null;
        if (dateFilter != ActivityDateFilter.ALL) {
            LocalDate today = LocalDate.now(clock.withZone(PRESENTATION_ZONE));
            LocalDate startDate = dateFilter == ActivityDateFilter.TODAY
                    ? today
                    : today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            LocalDate endDate = dateFilter == ActivityDateFilter.TODAY
                    ? startDate.plusDays(1)
                    : startDate.plusWeeks(1);
            startsFrom = startDate.atStartOfDay(PRESENTATION_ZONE).toOffsetDateTime()
                    .withOffsetSameInstant(ZoneOffset.UTC);
            startsBefore = endDate.atStartOfDay(PRESENTATION_ZONE).toOffsetDateTime()
                    .withOffsetSameInstant(ZoneOffset.UTC);
        }

        Page<Activity> matches = activityRepository.searchPublished(
                searchPattern(query), category, commune, startsFrom, startsBefore, appliedNearKm,
                viewerCoordinates == null || appliedNearKm == null ? null : viewerCoordinates.latitude(),
                viewerCoordinates == null || appliedNearKm == null ? null : viewerCoordinates.longitude(),
                PageRequest.of(Math.min(Math.max(page, 0), MAX_PAGE_INDEX), PAGE_SIZE));

        Map<UUID, String> organizerNames = organizerNames(matches.getContent());
        Page<ActivityView> views = matches.map(activity -> toActivityView(activity, organizerNames, viewerCoordinates));
        return new ActivitySearchResult(views, proximityUnavailable);
    }

    @Transactional(readOnly = true)
    public Optional<ActivityView> findPublishedActivity(UUID activityId, String authenticatedEmail) {
        return activityRepository.findByIdAndStatus(activityId, ActivityStatus.PUBLISHED)
                .map(activity -> toActivityView(activity, organizerNames(List.of(activity)),
                        viewerCoordinates(authenticatedEmail)));
    }

    @Transactional(readOnly = true)
    public java.util.List<String> categoryOptions() {
        return activityOptions.getCategoryOptions();
    }

    @Transactional(readOnly = true)
    public java.util.List<String> communeOptions() {
        return registrationOptions.getCommuneOptions();
    }

    private ActivityCoordinates viewerCoordinates(String authenticatedEmail) {
        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            return null;
        }
        return accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(authenticatedEmail))
                .filter(Account::isEligibleForAccess)
                .filter(account -> account.getAccountType() == AccountType.PERSON)
                .map(Account::getPersonProfile)
                .filter(profile -> profile != null && profile.isLocationEnabled())
                .map(ActivitySearchService::coordinatesFromProfile)
                .orElse(null);
    }

    private Map<UUID, String> organizerNames(List<Activity> activities) {
        List<UUID> activityIds = activities.stream().map(Activity::getId).toList();
        if (activityIds.isEmpty()) {
            return Map.of();
        }
        return activityRepository.findPublicOrganizerNames(activityIds).stream()
                .filter(projection -> projection.getOrganizerName() != null)
                .collect(Collectors.toMap(
                        projection -> UUID.fromString(projection.getActivityId()),
                        ActivityOrganizerProjection::getOrganizerName));
    }

    private static ActivityView toActivityView(Activity activity, Map<UUID, String> organizerNames,
                                               ActivityCoordinates viewerCoordinates) {
        return ActivityView.from(
                activity,
                activity.getStartsAt().atZoneSameInstant(PRESENTATION_ZONE).toOffsetDateTime(),
                organizerNames.get(activity.getId()),
                viewerCoordinates == null ? null : distanceKm(viewerCoordinates, activity));
    }

    private static ActivityCoordinates coordinatesFromProfile(PersonProfile profile) {
        if (profile.getApproximateLatitude() == null || profile.getApproximateLongitude() == null) {
            return null;
        }
        try {
            return new ActivityCoordinates(profile.getApproximateLatitude(), profile.getApproximateLongitude());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static BigDecimal distanceKm(ActivityCoordinates viewer, Activity activity) {
        if (activity.getLocationLatitude() == null || activity.getLocationLongitude() == null) {
            return null;
        }
        double firstLatitude = Math.toRadians(viewer.latitude().doubleValue());
        double secondLatitude = Math.toRadians(activity.getLocationLatitude().doubleValue());
        double latitudeDelta = secondLatitude - firstLatitude;
        double longitudeDelta = Math.toRadians(activity.getLocationLongitude().doubleValue()
                - viewer.longitude().doubleValue());
        double haversine = Math.pow(Math.sin(latitudeDelta / 2), 2)
                + Math.cos(firstLatitude) * Math.cos(secondLatitude)
                * Math.pow(Math.sin(longitudeDelta / 2), 2);
        double distance = EARTH_MEAN_RADIUS_KM * 2 * Math.asin(Math.sqrt(Math.min(1, haversine)));
        return BigDecimal.valueOf(distance).setScale(2, RoundingMode.HALF_UP);
    }

    private static String searchPattern(String query) {
        if (query == null) {
            return null;
        }
        String escaped = query.toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String configuredOption(String value, java.util.List<String> options,
                                           String field, String message) {
        String normalized = optional(value);
        if (normalized != null && !options.contains(normalized)) {
            throw new InvalidActivitySearchException(field, message);
        }
        return normalized;
    }
}
