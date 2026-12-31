package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityCoordinates;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneRules;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

@Service
public class ActivityCreationService {

    private static final ZoneId PRESENTATION_ZONE =
            ZoneId.of("America/Santiago");

    private static final int TITLE_MAX_LENGTH = 120;
    private static final int CATEGORY_MAX_LENGTH = 80;
    private static final int LOCATION_MAX_LENGTH = 200;
    private static final int DESCRIPTION_MAX_LENGTH = 2000;
    private static final int ACCESSIBILITY_OPTION_MAX_LENGTH = 200;
    private static final int ACCESSIBILITY_OPTIONS_MAX_LENGTH = 1000;

    private final AccountRepository accountRepository;
    private final OrganizationProfileRepository organizationProfileRepository;
    private final ActivityRepository activityRepository;
    private final ActivityOptionsProperties options;
    private final RegistrationOptionsProperties registrationOptions;
    private final Clock clock;

    public ActivityCreationService(
            AccountRepository accountRepository,
            OrganizationProfileRepository organizationProfileRepository,
            ActivityRepository activityRepository,
            ActivityOptionsProperties options,
            RegistrationOptionsProperties registrationOptions,
            Clock clock) {

        this.accountRepository = accountRepository;
        this.organizationProfileRepository = organizationProfileRepository;
        this.activityRepository = activityRepository;
        this.options = options;
        this.registrationOptions = registrationOptions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public void requireAuthorizedCreator(String email) {
        authorizedCreator(email);
    }

    @Transactional(readOnly = true)
    public Account getAuthorizedCreator(String email) {
        return authorizedCreator(email);
    }

    @Transactional
    public Account lockAuthorizedCreator(String email) {
        return authorizedCreator(email, true);
    }

    public ValidatedActivity validateForManagement(CreateActivityCommand command) {
        return validate(command);
    }

    @Transactional(readOnly = true)
    public java.util.List<String> getCategoryOptions() {
        return options.getCategoryOptions();
    }

    @Transactional(readOnly = true)
    public java.util.List<String> getCommuneOptions() {
        return registrationOptions.getCommuneOptions();
    }

    @Transactional
    public Activity create(String email, CreateActivityCommand command) {

        Account creator = authorizedCreator(email, true);
        ValidatedActivity validated = validate(command);

        OffsetDateTime now = OffsetDateTime.now(clock)
                .withOffsetSameInstant(ZoneOffset.UTC);

        Activity activity = new Activity(
                creator,
                validated.title(),
                validated.category(),
                validated.description(),
                validated.startsAt(),
                validated.durationMinutes(),
                validated.capacity(),
                validated.location(),
                validated.accessibilityOptions(),
                now,
                validated.commune(),
                validated.coordinates()
        );

        return activityRepository.saveAndFlush(activity);
    }

    private Account authorizedCreator(String email) {
        return authorizedCreator(email, false);
    }

    private Account authorizedCreator(String email, boolean lockForCreation) {

        String normalizedEmail =
                EmailAddressNormalizer.normalize(email);

        Account candidate = accountRepository
                .findByEmailNormalized(normalizedEmail)
                .orElseThrow(() -> new AccessDeniedException(
                        "La cuenta no está autorizada para crear actividades."
                ));

        Account account = lockForCreation
                ? accountRepository.findByIdForUpdate(candidate.getId())
                .orElseThrow(() -> new AccessDeniedException(
                        "La cuenta no está autorizada para crear actividades."
                ))
                : candidate;

        if (!account.isEligibleForAccess()) {

            throw new AccessDeniedException(
                    "La cuenta no está autorizada para crear actividades."
            );
        }

        boolean authorized = switch (account.getAccountType()) {

            case PERSON -> true;

            case ORGANIZATION -> lockForCreation
                    ? organizationProfileRepository
                    .findByAccountIdForUpdate(account.getId())
                    .map(profile -> profile.getVerificationState()
                            == OrganizationVerificationState.VERIFIED)
                    .orElse(false)

                    : organizationProfileRepository
                    .existsByAccountIdAndVerificationState(
                            account.getId(),
                            OrganizationVerificationState.VERIFIED
                    );

            case ADMIN -> false;
        };

        if (!authorized) {

            throw new AccessDeniedException(
                    "La cuenta no está autorizada para crear actividades."
            );
        }

        return account;
    }

    private ValidatedActivity validate(CreateActivityCommand command) {

        if (command == null) {

            throw invalid(
                    "title",
                    "Completa los datos de la actividad."
            );
        }

        String title = required(
                command.title(),
                "title",
                "Ingresa un título.",
                TITLE_MAX_LENGTH,
                "El título no puede superar 120 caracteres."
        );

        String category = required(
                command.category(),
                "category",
                "Selecciona una categoría.",
                CATEGORY_MAX_LENGTH,
                "La categoría no puede superar 80 caracteres."
        );

        if (!options.getCategoryOptions().contains(category)) {

            throw invalid(
                    "category",
                    "Selecciona una categoría disponible."
            );
        }

        if (command.date() == null) {
            throw invalid("date", "Ingresa la fecha de inicio.");
        }

        if (command.time() == null) {
            throw invalid("time", "Ingresa la hora de inicio.");
        }

        String location = required(
                command.location(),
                "location",
                "Ingresa el lugar de la actividad.",
                LOCATION_MAX_LENGTH,
                "El lugar no puede superar 200 caracteres."
        );

        String commune = optional(command.commune(), "commune", 100,
                "La comuna no puede superar 100 caracteres.");
        if (commune != null && !registrationOptions.getCommuneOptions().contains(commune)) {
            throw invalid("commune", "Selecciona una comuna disponible.");
        }

        ActivityCoordinates coordinates = activityCoordinates(command);

        if (command.durationMinutes() == null
                || command.durationMinutes() <= 0) {

            throw invalid(
                    "durationMinutes",
                    "La duración debe ser mayor que cero."
            );
        }

        if (command.capacity() == null || command.capacity() <= 0) {

            throw invalid(
                    "capacity",
                    "Los cupos deben ser mayores que cero."
            );
        }

        String description = optional(
                command.description(),
                "description",
                DESCRIPTION_MAX_LENGTH,
                "La descripción no puede superar 2000 caracteres."
        );

        String accessInput = optional(
                command.accessibilityOptions(),
                "accessibilityOptions",
                ACCESSIBILITY_OPTIONS_MAX_LENGTH,
                "Las opciones de accesibilidad no pueden superar 1000 caracteres."
        );

        Set<String> accessibilityOptions =
                parseAccessibilityOptions(accessInput);

        LocalDateTime localStart = LocalDateTime.of(
                command.date(),
                command.time()
        );

        ZoneRules zoneRules = PRESENTATION_ZONE.getRules();

        var validOffsets = zoneRules.getValidOffsets(localStart);

        if (validOffsets.size() != 1) {

            throw invalid(
                    "time",
                    "La hora no es válida para esa fecha. Elige otra hora."
            );
        }

        OffsetDateTime startsAt = localStart
                .atOffset(validOffsets.getFirst())
                .withOffsetSameInstant(ZoneOffset.UTC);

        if (!startsAt.toInstant().isAfter(clock.instant())) {

            throw invalid(
                    "date",
                    "La fecha y hora deben ser futuras."
            );
        }

        return new ValidatedActivity(
                title,
                category,
                location,
                command.durationMinutes(),
                command.capacity(),
                description,
                accessibilityOptions,
                startsAt,
                commune,
                coordinates
        );
    }

    private static ActivityCoordinates activityCoordinates(CreateActivityCommand command) {
        if (command.locationLatitude() == null && command.locationLongitude() == null) {
            return null;
        }
        if (command.locationLatitude() == null) {
            throw invalid("locationLatitude", "Completa la latitud y la longitud del lugar.");
        }
        if (command.locationLongitude() == null) {
            throw invalid("locationLongitude", "Completa la latitud y la longitud del lugar.");
        }
        try {
            return new ActivityCoordinates(command.locationLatitude(), command.locationLongitude());
        } catch (IllegalArgumentException exception) {
            throw invalid("locationLatitude", "Las coordenadas del lugar deben estar dentro de los rangos válidos.");
        }
    }

    private static String required(
            String value,
            String field,
            String requiredMessage,
            int maxLength,
            String lengthMessage) {

        if (value == null || value.isBlank()) {
            throw invalid(field, requiredMessage);
        }

        String normalized = value.strip();

        if (normalized.length() > maxLength) {
            throw invalid(field, lengthMessage);
        }

        return normalized;
    }

    private static String optional(
            String value,
            String field,
            int maxLength,
            String lengthMessage) {

        if (value == null || value.isBlank()) {
            return null;
        }

        String normalized = value.strip();

        if (normalized.length() > maxLength) {
            throw invalid(field, lengthMessage);
        }

        return normalized;
    }

    private static Set<String> parseAccessibilityOptions(String value) {

        if (value == null) {
            return Set.of();
        }

        Set<String> parsed = new LinkedHashSet<>();

        Arrays.stream(value.split("\\R"))
                .map(String::strip)
                .filter(option -> !option.isEmpty())
                .forEach(option -> {

                    if (option.length() > ACCESSIBILITY_OPTION_MAX_LENGTH) {

                        throw invalid(
                                "accessibilityOptions",
                                "Cada opción de accesibilidad no puede superar 200 caracteres."
                        );
                    }

                    parsed.add(option);
                });

        return Set.copyOf(parsed);
    }

    private static InvalidActivityDataException invalid(
            String field, String message) {

        return new InvalidActivityDataException(field, message);
    }

    public record ValidatedActivity(
            String title,
            String category,
            String location,
            int durationMinutes,
            int capacity,
            String description,
            Set<String> accessibilityOptions,
            OffsetDateTime startsAt,
            String commune,
            ActivityCoordinates coordinates) {
    }
}
