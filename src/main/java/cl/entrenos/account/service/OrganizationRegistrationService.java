package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.web.OrganizationRegistrationForm;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationSubmission;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.persistence.OrganizationSubmissionRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@Validated
public class OrganizationRegistrationService {

    private final AccountRepository accountRepository;
    private final OrganizationProfileRepository profileRepository;
    private final OrganizationSubmissionRepository submissionRepository;
    private final OrganizationRegistrationOptionsProperties registrationOptions;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public OrganizationRegistrationService(AccountRepository accountRepository, OrganizationProfileRepository profileRepository,
            OrganizationSubmissionRepository submissionRepository, OrganizationRegistrationOptionsProperties registrationOptions,
            PasswordEncoder passwordEncoder, ObjectMapper objectMapper,
            ApplicationEventPublisher eventPublisher, Clock clock) {
        this.accountRepository = accountRepository;
        this.profileRepository = profileRepository;
        this.submissionRepository = submissionRepository;
        this.registrationOptions = registrationOptions;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional
    public UUID register(@NotNull @Valid OrganizationRegistrationForm form) {

        String normalizedEmail =
                EmailAddressNormalizer.normalize(form.getEmail());
        String normalizedRut;

        try {
            normalizedRut = RutNormalizer.normalize(form.getRut());
        } catch (IllegalArgumentException exception) {
            throw new InvalidRegistrationDataException("rut", exception.getMessage());
        }

        if (accountRepository.existsByEmailNormalized(normalizedEmail)) {
            throw new EmailAlreadyRegisteredException();
        }

        if (profileRepository.existsByRutNormalized(normalizedRut)) {
            throw new InvalidRegistrationDataException("rut", "Ya existe una organización registrada con ese RUT.");
        }

        if (RegistrationPasswordPolicy.exceedsBcryptByteLimit(
                form.getPassword())) {

            throw new InvalidRegistrationDataException("password", RegistrationPasswordPolicy.BYTE_LENGTH_ERROR);
        }

        String orgType = form.getOrgType().strip();

        if (!registrationOptions.getOrganizationTypes().contains(orgType)) {
            throw new InvalidRegistrationDataException("orgType", "Selecciona un tipo de organización válido.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);

        Account account = Account.pendingOrganization(normalizedEmail, passwordEncoder.encode(form.getPassword()), now);

        try {accountRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException exception) {

            if (PersonRegistrationService.isEmailUniqueConstraintViolation(
                    exception)) {
                throw new EmailAlreadyRegisteredException();
            }

            throw exception;
        }

        OrganizationProfile profile = new OrganizationProfile(account.getId(), form.getLegalName().strip(),
                normalizedRut, normalizedEmail, orgType, form.getResponsibleName().strip(), OrganizationVerificationState.PENDING);

        try {
            profileRepository.saveAndFlush(profile);
        } catch (DataIntegrityViolationException exception) {

            if (isRutUniqueConstraintViolation(exception)) {
                throw new InvalidRegistrationDataException("rut", "Ya existe una organización registrada con ese RUT.");
            }

            throw exception;
        }

        String submittedFields = serializeSubmittedFields(profile);

        OrganizationSubmission submission = new OrganizationSubmission(account.getId(), submittedFields, now);

        submissionRepository.saveAndFlush(submission);
        eventPublisher.publishEvent(new OrganizationRegistrationEmailSender.Registered(normalizedEmail));
        return account.getId();
    }

    private String serializeSubmittedFields(OrganizationProfile profile) {

        Map<String, String> fields = Map.of(
                "legalName", profile.getLegalName(),
                "rut", profile.getRutNormalized(),
                "email", profile.getContactEmail(),
                "orgType", profile.getOrgType(),
                "responsibleName", profile.getResponsibleName()
        );

        try {
            return objectMapper.writeValueAsString(fields);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("No fue posible guardar los antecedentes de la organización.", exception);
        }
    }

    private boolean isRutUniqueConstraintViolation(Throwable failure) {

        for (Throwable cause = failure;
             cause != null;
             cause = cause.getCause()) {

            if (cause instanceof ConstraintViolationException violation) {
                String name = violation.getConstraintName();

                if (name != null
                        && name.toLowerCase(Locale.ROOT).matches(
                        "(?:.*\\.)?uq_organization_rut_normalized(?:_index_[a-z0-9]+)?")) {
                    return true;
                }
            }
        }

        return false;
    }
}