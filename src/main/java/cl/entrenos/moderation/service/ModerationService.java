package cl.entrenos.moderation.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.account.service.OrganizationVerificationService;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.service.ActivityManagementService;
import cl.entrenos.moderation.domain.ModerationDecision;
import cl.entrenos.moderation.domain.ModerationReason;
import cl.entrenos.moderation.domain.ModerationReport;
import cl.entrenos.moderation.domain.ModerationReportStatus;
import cl.entrenos.moderation.domain.ModerationTargetType;
import cl.entrenos.moderation.domain.PersonSanction;
import cl.entrenos.moderation.persistence.ModerationReportRepository;
import cl.entrenos.moderation.persistence.PersonSanctionRepository;
import cl.entrenos.trust.service.TrustAccessPolicy;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ModerationService {

    private static final int OTHER_DESCRIPTION_MAX_CODE_POINTS = 2_000;
    private static final int ADMIN_REASON_MAX_CODE_POINTS = 500;

    private final AccountRepository accountRepository;
    private final ActivityRepository activityRepository;
    private final OrganizationProfileRepository organizationProfileRepository;
    private final ModerationReportRepository reportRepository;
    private final PersonSanctionRepository sanctionRepository;
    private final OrganizationVerificationService organizationVerificationService;
    private final ActivityManagementService activityManagementService;
    private final TrustAccessPolicy trustAccessPolicy;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public ModerationService(AccountRepository accountRepository,
                             ActivityRepository activityRepository,
                             OrganizationProfileRepository organizationProfileRepository,
                             ModerationReportRepository reportRepository,
                             PersonSanctionRepository sanctionRepository,
                             OrganizationVerificationService organizationVerificationService,
                             ActivityManagementService activityManagementService,
                             TrustAccessPolicy trustAccessPolicy,
                             JdbcTemplate jdbcTemplate,
                             Clock clock) {
        this.accountRepository = accountRepository;
        this.activityRepository = activityRepository;
        this.organizationProfileRepository = organizationProfileRepository;
        this.reportRepository = reportRepository;
        this.sanctionRepository = sanctionRepository;
        this.organizationVerificationService = organizationVerificationService;
        this.activityManagementService = activityManagementService;
        this.trustAccessPolicy = trustAccessPolicy;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    @Transactional
    public ReportConfirmation createReport(String authenticatedEmail, CreateReportCommand command) {
        Account reporter = requireEligibleReporter(authenticatedEmail);
        if (command == null || command.targetType() == null || command.reason() == null) {
            throw badRequest("Completa el tipo de objeto y el motivo de la denuncia.");
        }
        String other = validateOtherDescription(command.reason(), command.otherDescription());
        Account targetAccount = null;
        Activity targetActivity = null;
        switch (command.targetType()) {
            case PERSON -> {
                requireOnlyAccountTarget(command);
                targetAccount = findTargetAccount(command.targetAccountId(), AccountType.PERSON);
                if (targetAccount.getId().equals(reporter.getId())) throw badRequest("No puedes denunciar tu propia cuenta.");
            }
            case ORGANIZATION -> {
                requireOnlyAccountTarget(command);
                targetAccount = findTargetAccount(command.targetAccountId(), AccountType.ORGANIZATION);
                if (!organizationProfileRepository.existsById(targetAccount.getId())) {
                    throw notFound("La organización no está disponible.");
                }
            }
            case ACTIVITY -> {
                if (command.targetActivityId() == null || command.targetAccountId() != null) {
                    throw badRequest("Indica una actividad y no una cuenta.");
                }
                targetActivity = activityRepository.findById(command.targetActivityId())
                        .orElseThrow(() -> notFound("La actividad no está disponible."));
            }
        }
        ModerationReport report = new ModerationReport(reporter, command.targetType(), targetAccount,
                targetActivity, command.reason(), command.reason() == ModerationReason.OTROS ? other : null, now());
        report = reportRepository.saveAndFlush(report);
        return new ReportConfirmation(report.getId(), report.getStatus());
    }

    @Transactional(readOnly = true)
    public List<ReportView> pendingReports(String authenticatedEmail) {
        requireAdmin(authenticatedEmail);
        return reportRepository.findByStatusOrderByCreatedAtAscIdAsc(ModerationReportStatus.PENDING)
                .stream().map(this::view).toList();
    }

    @Transactional
    public ReportView decide(String authenticatedEmail, UUID reportId,
                             ModerationDecision decision, String decisionReason) {
        Account admin = requireAdmin(authenticatedEmail);
        String normalizedReason = requiredReason(decisionReason);
        if (decision == null) throw badRequest("Selecciona una decisión.");
        ModerationReport report = reportRepository.findByIdForUpdate(reportId)
                .orElseThrow(() -> notFound("La denuncia no está disponible."));
        if (report.getStatus() != ModerationReportStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La denuncia ya fue resuelta.");
        }
        if (decision == ModerationDecision.CONFIRMED_VIOLATION) applyConfirmedConsequence(report, admin, normalizedReason);
        report.resolve(admin, decision, normalizedReason, now());
        reportRepository.saveAndFlush(report);
        return view(report);
    }

    @Transactional
    public void liftPersonSanction(String authenticatedEmail, UUID accountId, String reason) {
        Account admin = requireAdmin(authenticatedEmail);
        String normalizedReason = requiredReason(reason);
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> notFound("La cuenta no está disponible."));
        if (account.getAccountType() != AccountType.PERSON) throw badRequest("La sanción corresponde a una persona.");
        PersonSanction sanction = sanctionRepository.findFirstByAccount_IdAndActiveTrueOrderByIssuedAtDesc(accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "No hay una sanción activa para levantar."));
        sanction = sanctionRepository.findByIdForUpdate(sanction.getId()).orElseThrow();
        if (!sanction.isActive()) throw new ResponseStatusException(HttpStatus.CONFLICT, "La sanción ya fue levantada.");
        sanction.lift(admin, normalizedReason, now());
        account.unblockByModeration();
        sanctionRepository.saveAndFlush(sanction);
        accountRepository.saveAndFlush(account);
    }

    private void applyConfirmedConsequence(ModerationReport report, Account admin, String reason) {
        switch (report.getTargetType()) {
            case PERSON -> sanctionPerson(report, admin);
            case ORGANIZATION -> revokeOrganization(report.getTargetAccount().getId(), admin, reason);
            case ACTIVITY -> activityManagementService.cancelForConfirmedViolation(report.getTargetActivity().getId());
        }
    }

    private void sanctionPerson(ModerationReport report, Account admin) {
        Account person = accountRepository.findByIdForUpdate(report.getTargetAccount().getId())
                .orElseThrow(() -> notFound("La cuenta denunciada no está disponible."));
        if (person.getAccountType() != AccountType.PERSON) throw badRequest("El objeto denunciado no es una persona.");
        boolean hasActiveSanction = sanctionRepository.existsByAccount_IdAndActiveTrue(person.getId());
        if (!person.isModerationBlocked()) {
            person.blockByModeration();
            accountRepository.saveAndFlush(person);
        }
        if (!hasActiveSanction) {
            sanctionRepository.saveAndFlush(new PersonSanction(person, report, admin, now()));
        }
        jdbcTemplate.update("DELETE FROM account_session WHERE account_id = ?", person.getId());
    }

    private void revokeOrganization(UUID organizationId, Account admin, String reason) {
        Account organization = accountRepository.findByIdForUpdate(organizationId)
                .orElseThrow(() -> notFound("La organización denunciada no está disponible."));
        if (organization.getAccountType() != AccountType.ORGANIZATION) throw badRequest("El objeto denunciado no es una organización.");
        OrganizationProfile profile = organizationProfileRepository.findByAccountIdForUpdate(organizationId)
                .orElseThrow(() -> notFound("El perfil de la organización no está disponible."));
        if (profile.getVerificationState() == OrganizationVerificationState.REVOKED) return;
        if (profile.getVerificationState() != OrganizationVerificationState.VERIFIED) return;
        organizationVerificationService.revokeOrganizationForConfirmedViolation(
                organizationId, admin.getEmailNormalized(), reason);
    }

    private Account findTargetAccount(UUID targetId, AccountType expected) {
        if (targetId == null) throw badRequest("Indica la cuenta denunciada.");
        Account target = accountRepository.findById(targetId)
                .orElseThrow(() -> notFound("La cuenta denunciada no está disponible."));
        if (target.getAccountType() != expected) throw badRequest("El tipo de cuenta no coincide con el objeto denunciado.");
        return target;
    }

    private static void requireOnlyAccountTarget(CreateReportCommand command) {
        if (command.targetAccountId() == null || command.targetActivityId() != null) {
            throw badRequest("Indica una cuenta y no una actividad.");
        }
    }

    private Account requireEligibleReporter(String email) {
        if (email == null || email.isBlank()) throw new AccessDeniedException("Se requiere una cuenta personal elegible.");
        return accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(email))
                .filter(trustAccessPolicy::isEligiblePerson)
                .orElseThrow(() -> new AccessDeniedException("Se requiere una cuenta personal elegible."));
    }

    private Account requireAdmin(String email) {
        if (email == null || email.isBlank()) throw new AccessDeniedException("Se requiere una cuenta ADMIN activa.");
        return accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(email))
                .filter(account -> account.getAccountType() == AccountType.ADMIN && account.isEligibleForAccess())
                .orElseThrow(() -> new AccessDeniedException("Se requiere una cuenta ADMIN activa."));
    }

    private static String requiredReason(String reason) {
        if (reason == null || reason.isBlank()) throw invalidRequest();
        if (reason.codePointCount(0, reason.length()) > ADMIN_REASON_MAX_CODE_POINTS) {
            throw invalidRequest();
        }
        String normalized = reason.strip();
        return normalized;
    }

    private static String validateOtherDescription(ModerationReason reason, String description) {
        if (description != null
                && description.codePointCount(0, description.length()) > OTHER_DESCRIPTION_MAX_CODE_POINTS) {
            throw invalidRequest();
        }
        String normalized = description == null ? null : description.strip();
        if (reason == ModerationReason.OTROS) {
            if (normalized == null || normalized.isBlank()) {
                throw invalidRequest();
            }
            return normalized;
        }
        if (normalized != null && !normalized.isBlank()) throw invalidRequest();
        return null;
    }

    private ReportView view(ModerationReport report) {
        UUID targetId;
        String targetName;
        if (report.getTargetType() == ModerationTargetType.ACTIVITY) {
            Activity activity = report.getTargetActivity();
            targetId = activity.getId();
            targetName = activity.getTitle();
        } else {
            Account account = report.getTargetAccount();
            targetId = account.getId();
            targetName = account.getAccountType() == AccountType.ORGANIZATION
                    ? organizationProfileRepository.findById(account.getId()).map(p -> p.getLegalName()).orElse("Organización")
                    : account.getPersonProfile() == null ? "Persona" : account.getPersonProfile().getDisplayName();
        }
        return new ReportView(report.getId(), report.getTargetType(), targetId, targetName,
                report.getReason(), report.getReason().label(), report.getOtherDescription(), report.getStatus(), report.getCreatedAt(),
                report.getDecision(), report.getDecisionReason(), report.getReviewedAt());
    }

    private OffsetDateTime now() { return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }
    private static ResponseStatusException badRequest(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private static ResponseStatusException invalidRequest() {
        return badRequest("La solicitud no es válida.");
    }
    private static ResponseStatusException notFound(String message) { return new ResponseStatusException(HttpStatus.NOT_FOUND, message); }

    public record CreateReportCommand(ModerationTargetType targetType, UUID targetAccountId,
                                      UUID targetActivityId, ModerationReason reason, String otherDescription) { }
    public record ReportConfirmation(UUID id, ModerationReportStatus status) { }
    public record ReportView(UUID id, ModerationTargetType targetType, UUID targetId, String targetName,
                             ModerationReason reason, String reasonLabel, String otherDescription, ModerationReportStatus status,
                             OffsetDateTime createdAt, ModerationDecision decision,
                             String decisionReason, OffsetDateTime reviewedAt) { }
}
