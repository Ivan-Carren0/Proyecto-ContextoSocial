package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCoordinates;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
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
    private final OrganizationProfileRepository organizationProfileRepository;
    private final ActivityOptionsProperties activityOptions;
    private final RegistrationOptionsProperties registrationOptions;
    private final Clock clock;

    public ActivitySearchService(AccountRepository accountRepository,
                                 ActivityRepository activityRepository,
                                 OrganizationProfileRepository organizationProfileRepository,
                                 ActivityOptionsProperties activityOptions,
                                 RegistrationOptionsProperties registrationOptions,
                                 Clock clock) {
        this.accountRepository = accountRepository;
        this.activityRepository = activityRepository;
        this.organizationProfileRepository = organizationProfileRepository;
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

        Map<UUID, String> organizationNames = organizationNames(matches.getContent());
        Page<ActivityView> views = matches.map(activity -> ActivityView.from(
                activity,
                activity.getStartsAt().atZoneSameInstant(PRESENTATION_ZONE).toOffsetDateTime(),
                organizerName(activity, organizationNames),
                viewerCoordinates == null ? null : distanceKm(viewerCoordinates, activity)));
        return new ActivitySearchResult(views, proximityUnavailable);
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

    private Map<UUID, String> organizationNames(List<Activity> activities) {
        List<UUID> organizationIds = activities.stream()
                .map(Activity::getCreator)
                .filter(creator -> creator.getAccountType() == AccountType.ORGANIZATION)
                .map(Account::getId)
                .distinct()
                .toList();
        if (organizationIds.isEmpty()) {
            return Map.of();
        }
        return organizationProfileRepository.findByAccountIdIn(organizationIds).stream()
                .collect(Collectors.toMap(OrganizationProfile::getAccountId,
                        OrganizationProfile::getLegalName, (first, ignored) -> first));
    }

    private static String organizerName(Activity activity, Map<UUID, String> organizationNames) {
        Account creator = activity.getCreator();
        return switch (creator.getAccountType()) {
            case PERSON -> creator.getPersonProfile() == null
                    ? null
                    : creator.getPersonProfile().getDisplayName();
            case ORGANIZATION -> organizationNames.get(creator.getId());
            case ADMIN -> null;
        };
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
