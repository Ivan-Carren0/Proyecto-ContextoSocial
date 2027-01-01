package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.LocationCoordinates;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.PersonProfileRepository;
import cl.entrenos.trust.persistence.AccountBlockRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Year;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Service
public class PersonProfileService {

    private static final int DISPLAY_NAME_MAX_LENGTH = 100;
    private static final int PERSONAL_GOAL_MAX_LENGTH = 120;
    private static final int COMMUNE_MAX_LENGTH = 100;
    private static final int INTERESTS_MAX_COUNT = 6;
    private static final int SUPPORT_NEEDS_MAX_LENGTH = 2000;

    private final AccountRepository accountRepository;
    private final PersonProfileRepository profileRepository;
    private final AccountBlockRepository accountBlockRepository;
    private final RegistrationOptionsProperties registrationOptions;
    private final Clock clock;

    public PersonProfileService(AccountRepository accountRepository,
                                PersonProfileRepository profileRepository,
                                AccountBlockRepository accountBlockRepository,
                                RegistrationOptionsProperties registrationOptions,
                                Clock clock) {
        this.accountRepository = accountRepository;
        this.profileRepository = profileRepository;
        this.accountBlockRepository = accountBlockRepository;
        this.registrationOptions = registrationOptions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PersonProfileView getOwnProfile(String authenticatedEmail) {
        Account account = requireOwnPerson(authenticatedEmail);
        return ownView(account, requireProfile(account));
    }

    @Transactional(readOnly = true)
    public TextSize textSizeForViewer(String authenticatedEmail) {
        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            return TextSize.STANDARD;
        }
        return accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(authenticatedEmail))
                .filter(PersonProfileService::isEligiblePerson)
                .map(Account::getPersonProfile)
                .map(PersonProfile::getTextSize)
                .orElse(TextSize.STANDARD);
    }

    @Transactional
    public PersonProfileView updateOwnProfile(String authenticatedEmail, UpdatePersonProfileCommand command) {
        Account account = requireOwnPerson(authenticatedEmail);
        PersonProfile profile = requireProfile(account);
        ValidatedProfile validated = validate(command, profile);
        profile.updateProfile(validated.displayName(), validated.birthYear(), validated.personalGoal(),
                validated.commune(), validated.interests(), validated.textSize(), validated.supportNeeds());
        profile.updateLocationPreference(validated.locationEnabled(), validated.locationCoordinates());
        profileRepository.saveAndFlush(profile);
        return ownView(account, profile);
    }

    @Transactional(readOnly = true)
    public PublicPersonProfileView getPublicProfile(UUID accountId) {
        return getPublicProfile(accountId, null);
    }

    @Transactional(readOnly = true)
    public PublicPersonProfileView getPublicProfile(UUID accountId, String viewerEmail) {
        Account account = accountRepository.findById(accountId)
                .filter(PersonProfileService::isPubliclyVisiblePerson)
                .orElseThrow(PersonProfileNotFoundException::new);
        if (viewerEmail != null && !viewerEmail.isBlank()) {
            UUID viewerId = accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(viewerEmail))
                    .map(Account::getId).orElse(null);
            if (viewerId != null && !viewerId.equals(accountId)
                    && accountBlockRepository.existsByBlocker_IdAndBlocked_IdAndActiveTrue(accountId, viewerId)) {
                throw new PersonProfileNotFoundException();
            }
        }
        PersonProfile profile = account.getPersonProfile();
        if (profile == null) {
            throw new PersonProfileNotFoundException();
        }
        return new PublicPersonProfileView(profile.getDisplayName(), account.getEmailNormalized(),
                profile.getPersonalGoal(), profile.getCommune(), profile.getInterests());
    }

    private Account requireOwnPerson(String authenticatedEmail) {
        String normalizedEmail = EmailAddressNormalizer.normalize(authenticatedEmail);
        Account account = accountRepository.findByEmailNormalized(normalizedEmail)
                .orElseThrow(() -> new AccessDeniedException("La cuenta no puede editar un perfil personal."));
        if (!isEligiblePerson(account)) {
            throw new AccessDeniedException("La cuenta no puede editar un perfil personal.");
        }
        return account;
    }

    private static boolean isEligiblePerson(Account account) {
        return account.getAccountType() == AccountType.PERSON && account.isEligibleForAccess();
    }

    private static boolean isPubliclyVisiblePerson(Account account) {
        return account.getAccountType() == AccountType.PERSON
                && account.getStatus() == AccountStatus.ACTIVE
                && account.isEmailVerified()
                && account.isAdminApproved();
    }

    private static PersonProfile requireProfile(Account account) {
        PersonProfile profile = account.getPersonProfile();
        if (profile == null) {
            throw new PersonProfileNotFoundException();
        }
        return profile;
    }

    private static PersonProfileView ownView(Account account, PersonProfile profile) {
        return new PersonProfileView(account.getId(), account.getEmailNormalized(), profile.getDisplayName(),
                profile.getBirthYear(), profile.getPersonalGoal(), profile.getCommune(), profile.getInterests(),
                profile.getTextSize(), profile.getSupportNeeds(), profile.isLocationEnabled());
    }

    private ValidatedProfile validate(UpdatePersonProfileCommand command, PersonProfile profile) {
        if (command == null) {
            throw invalid("displayName", "Completa los datos del perfil.");
        }
        String displayName = required(command.displayName(), "displayName", "Ingresa tu nombre.",
                DISPLAY_NAME_MAX_LENGTH, "El nombre no puede superar 100 caracteres.");
        if (command.birthYear() == null || command.birthYear() < 1
                || command.birthYear() > Year.now(clock).getValue()) {
            throw invalid("birthYear", "Ingresa un año de nacimiento válido.");
        }
        String personalGoal = optional(command.personalGoal(), "personalGoal", PERSONAL_GOAL_MAX_LENGTH,
                "El objetivo no puede superar 120 caracteres.");
        if (personalGoal != null && !registrationOptions.getPersonalGoalOptions().contains(personalGoal)) {
            throw invalid("personalGoal", "Selecciona un objetivo disponible en el formulario.");
        }
        String commune = optional(command.commune(), "commune", COMMUNE_MAX_LENGTH,
                "La comuna no puede superar 100 caracteres.");
        if (commune != null && !registrationOptions.getCommuneOptions().contains(commune)) {
            throw invalid("commune", "Selecciona una comuna disponible en el formulario.");
        }
        Set<String> interests = command.interests() == null ? Set.of() : new LinkedHashSet<>(command.interests());
        if (interests.size() > INTERESTS_MAX_COUNT || !InterestCatalog.containsAll(interests)) {
            throw invalid("interests", "Selecciona hasta seis intereses disponibles en el formulario.");
        }
        if (command.textSize() == null) {
            throw invalid("textSize", "Selecciona un tamaño de texto disponible.");
        }
        String supportNeeds = optional(command.supportNeeds(), "supportNeeds", SUPPORT_NEEDS_MAX_LENGTH,
                "Las necesidades de apoyo no pueden superar 2000 caracteres.");
        LocationCoordinates locationCoordinates = locationCoordinates(command, profile);
        return new ValidatedProfile(displayName, command.birthYear(), personalGoal, commune,
                Set.copyOf(interests), command.textSize(), supportNeeds, command.locationEnabled(),
                locationCoordinates);
    }

    private static LocationCoordinates locationCoordinates(UpdatePersonProfileCommand command,
                                                           PersonProfile profile) {
        if (!command.locationEnabled()) {
            return null;
        }
        if (command.approximateLatitude() == null && command.approximateLongitude() == null
                && profile.isLocationEnabled()) {
            try {
                return new LocationCoordinates(profile.getApproximateLatitude(), profile.getApproximateLongitude());
            } catch (IllegalArgumentException exception) {
                throw invalid("locationEnabled",
                        "La ubicación guardada no es válida. Solicítala nuevamente o desactívala.");
            }
        }
        try {
            return new LocationCoordinates(command.approximateLatitude(), command.approximateLongitude());
        } catch (IllegalArgumentException exception) {
            throw invalid("locationEnabled",
                    "La ubicación no es válida. Solicítala nuevamente o desactívala para usar la comuna manual.");
        }
    }

    private static String required(String value, String field, String requiredMessage,
                                   int maxLength, String lengthMessage) {
        if (value == null || value.isBlank()) {
            throw invalid(field, requiredMessage);
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw invalid(field, lengthMessage);
        }
        return normalized;
    }

    private static String optional(String value, String field, int maxLength, String lengthMessage) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw invalid(field, lengthMessage);
        }
        return normalized;
    }

    private static InvalidPersonProfileException invalid(String field, String message) {
        return new InvalidPersonProfileException(field, message);
    }

    private record ValidatedProfile(String displayName, int birthYear, String personalGoal, String commune,
                                    Set<String> interests, TextSize textSize, String supportNeeds,
                                    boolean locationEnabled, LocationCoordinates locationCoordinates) {
    }
}
