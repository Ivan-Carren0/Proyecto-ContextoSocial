package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountToken;
import cl.entrenos.account.domain.LocationCoordinates;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.TokenPurpose;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AccountTokenRepository;
import cl.entrenos.account.web.RegistrationForm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

@Service
@Validated
public class PersonRegistrationService {

    private static final int MIN_BIRTH_YEAR = 1;
    private static final String EMAIL_UNIQUE_CONSTRAINT = "uq_account_email_normalized";

    private final AccountRepository accountRepository;
    private final AccountTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final RegistrationEmailSender emailSender;
    private final RegistrationOptionsProperties registrationOptions;
    private final Clock clock;
    private final Duration tokenTtl;
    private final VerificationTokenGenerator tokenGenerator;

    public PersonRegistrationService(AccountRepository accountRepository,
                                     AccountTokenRepository tokenRepository,
                                     PasswordEncoder passwordEncoder,
                                     RegistrationEmailSender emailSender,
                                     RegistrationOptionsProperties registrationOptions,
                                     VerificationTokenGenerator tokenGenerator,
                                     Clock clock,
                                     @Value("${entrenos.registration.verification-token-ttl:PT24H}") Duration tokenTtl) {
        this.accountRepository = accountRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailSender = emailSender;
        this.registrationOptions = registrationOptions;
        this.tokenGenerator = tokenGenerator;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
    }

    @Transactional
    public void register(@Valid RegistrationForm form) {
        String normalizedEmail = EmailAddressNormalizer.normalize(form.getEmail());
        if (accountRepository.existsByEmailNormalized(normalizedEmail)) {
            throw new EmailAlreadyRegisteredException();
        }

        int currentYear = OffsetDateTime.now(clock).getYear();
        if (form.getBirthYear() == null || form.getBirthYear() < MIN_BIRTH_YEAR
                || form.getBirthYear() > currentYear) {
            throw new InvalidRegistrationDataException("birthYear", "Ingresa un año de nacimiento válido.");
        }
        if (RegistrationPasswordPolicy.exceedsBcryptByteLimit(form.getPassword())) {
            throw new InvalidRegistrationDataException("password", RegistrationPasswordPolicy.BYTE_LENGTH_ERROR);
        }
        Set<String> selectedInterests = form.getInterests() == null ? Set.of() : form.getInterests();
        if (!InterestCatalog.containsAll(selectedInterests)) {
            throw new InvalidRegistrationDataException("interests", "Selecciona intereses disponibles en el formulario.");
        }
        String personalGoal = normalizeOptional(form.getPersonalGoal());
        if (personalGoal != null && !registrationOptions.getPersonalGoalOptions().contains(personalGoal)) {
            throw new InvalidRegistrationDataException("personalGoal", "Selecciona un objetivo disponible en el formulario.");
        }
        String commune = normalizeOptional(form.getCommune());
        if (commune != null && !registrationOptions.getCommuneOptions().contains(commune)) {
            throw new InvalidRegistrationDataException("commune", "Selecciona una comuna disponible en el formulario.");
        }
        LocationCoordinates coordinates = locationCoordinates(form);

        OffsetDateTime now = OffsetDateTime.now(clock);
        Account account = Account.pendingPerson(normalizedEmail,
                passwordEncoder.encode(form.getPassword()), now);
        PersonProfile profile = new PersonProfile(
                form.getDisplayName().strip(),
                form.getBirthYear(),
                personalGoal,
                commune,
                new LinkedHashSet<>(selectedInterests));
        profile.updateLocationPreference(form.isLocationEnabled(), coordinates);
        account.attachPersonProfile(profile);

        try {
            accountRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException exception) {
            if (isEmailUniqueConstraintViolation(exception)) {
                throw new EmailAlreadyRegisteredException();
            }
            throw exception;
        }

        String rawToken = tokenGenerator.generate();
        AccountToken token = new AccountToken(account, TokenPurpose.EMAIL_VERIFICATION,
                TokenHasher.sha256(rawToken), now, now.plus(tokenTtl));
        tokenRepository.save(token);

        emailSender.sendVerification(normalizedEmail, rawToken);
    }

    private static String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static LocationCoordinates locationCoordinates(RegistrationForm form) {
        if (!form.isLocationEnabled()) {
            return null;
        }
        try {
            return new LocationCoordinates(form.getApproximateLatitude(), form.getApproximateLongitude());
        } catch (IllegalArgumentException exception) {
            throw new InvalidRegistrationDataException("locationEnabled",
                    "La ubicación no es válida. Solicítala nuevamente o continúa con la comuna manual.");
        }
    }

    static boolean isEmailUniqueConstraintViolation(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException constraintViolation) {
                String constraintName = constraintViolation.getConstraintName();
                if (constraintName != null && constraintName.toLowerCase(Locale.ROOT)
                        .matches("(?:.*\\.)?" + EMAIL_UNIQUE_CONSTRAINT + "(?:_index_[a-z0-9]+)?")) {
                    return true;
                }
            }
        }
        return false;
    }
}
