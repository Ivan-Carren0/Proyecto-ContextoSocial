package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.AdminAccountReview;
import cl.entrenos.account.domain.OrganizationVerificationRevocation;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AdminAccountReviewRepository;
import cl.entrenos.account.persistence.OrganizationVerificationRevocationRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityCancellationNoticeRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.domain.ActivityCancellationNotice;
import cl.entrenos.activity.service.OrganizationActivitiesCancelledEvent;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class OrganizationVerificationService {
    private final AccountRepository accountRepository;
    private final OrganizationProfileRepository profileRepository;
    private final AdminAccountReviewRepository reviewRepository;
    private final OrganizationVerificationRevocationRepository revocationRepository;
    private final ActivityRepository activityRepository;
    private final ActivityEnrollmentRepository enrollmentRepository;
    private final ActivityCancellationNoticeRepository cancellationNoticeRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public OrganizationVerificationService(
            AccountRepository accountRepository,
            OrganizationProfileRepository profileRepository,
            AdminAccountReviewRepository reviewRepository,
            OrganizationVerificationRevocationRepository revocationRepository,
            ActivityRepository activityRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            ActivityCancellationNoticeRepository cancellationNoticeRepository,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.profileRepository = profileRepository;
        this.reviewRepository = reviewRepository;
        this.revocationRepository = revocationRepository;
        this.activityRepository = activityRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.cancellationNoticeRepository = cancellationNoticeRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<OrganizationProfile> findOrganizationsByState(
            String adminEmail,
            OrganizationVerificationState state) {

        requireAdmin(adminEmail);

        if (state == null) {
            throw new IllegalArgumentException("El estado de verificación es obligatorio.");
        }

        return profileRepository.findByVerificationStateOrderByLegalNameAsc(state);
    }

    @Transactional
    public void reviewOrganization(
            UUID accountId,
            String adminEmail,
            ReviewDecision decision,
            String reason) {

        Account admin = requireAdmin(adminEmail);

        if (decision == null) {
            throw new IllegalArgumentException("La decisión es obligatoria.");
        }

        String normalizedReason = validateReason(reason);
        Account organization = requireOrganizationForUpdate(accountId);

        OrganizationProfile profile = profileRepository
                .findByAccountIdForUpdate(accountId)
                .orElseThrow(() -> new IllegalArgumentException("No existe el perfil de la organización."));

        if (organization.getStatus() != AccountStatus.PENDING_REVIEW
                || organization.isAdminApproved()
                || profile.getVerificationState()
                != OrganizationVerificationState.PENDING) {

            throw new IllegalStateException("La organización no está pendiente de revisión.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        organization.applyOrganizationDecision(decision);

        if (decision == ReviewDecision.APPROVE) {
            profile.approveVerification();
        } else {
            profile.rejectVerification();
        }

        reviewRepository.save(
                new AdminAccountReview(organization, admin, decision, normalizedReason, now)
        );

        eventPublisher.publishEvent(
                new OrganizationVerificationEmailSender.Result(organization.getEmailNormalized(), profile.getVerificationState())
        );
    }

    @Transactional
    public int revokeOrganization(UUID accountId, String adminEmail, String reason) {
        return revokeOrganization(accountId, adminEmail, reason, false);
    }

    /** Uses the same audited revocation but places cancellation notices in V13's durable outbox. */
    @Transactional
    public int revokeOrganizationForConfirmedViolation(UUID accountId, String adminEmail, String reason) {
        return revokeOrganization(accountId, adminEmail, reason, true);
    }

    private int revokeOrganization(UUID accountId, String adminEmail, String reason, boolean durableNotices) {

        Account admin = requireAdmin(adminEmail);
        String normalizedReason = validateReason(reason);
        Account organization = requireOrganizationForUpdate(accountId);

        OrganizationProfile profile = profileRepository
                .findByAccountIdForUpdate(accountId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No existe el perfil de la organización."
                ));

        if (organization.getStatus() != AccountStatus.ACTIVE
                || !organization.isAdminApproved()
                || profile.getVerificationState()
                != OrganizationVerificationState.VERIFIED) {

            throw new IllegalStateException("La organización no tiene una verificación vigente.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        profile.revokeVerification();

        List<Activity> activities = activityRepository
                .findByCreator_IdAndStatusForUpdate(accountId, ActivityStatus.PUBLISHED);

        List<UUID> cancelledActivityIds = new ArrayList<>();

        for (Activity activity : activities) {

            if (activity.cancelForOrganizationRevocation(now)) {
                cancelledActivityIds.add(activity.getId());
            }
        }

        if (durableNotices && !cancelledActivityIds.isEmpty()) {
            List<ActivityCancellationNotice> notices = enrollmentRepository
                    .findConfirmedCancellationRecipients(cancelledActivityIds)
                    .stream()
                    .map(row -> new ActivityCancellationNotice(
                            row.getActivityId(), row.getPersonId(),
                            row.getEmail(), row.getActivityTitle(), now))
                    .toList();
            if (!notices.isEmpty()) cancellationNoticeRepository.saveAllAndFlush(notices);
            for (UUID cancelledActivityId : cancelledActivityIds) {
                enrollmentRepository.cancelConfirmedForActivity(cancelledActivityId, now);
            }
        }

        revocationRepository.save(
                new OrganizationVerificationRevocation(accountId, admin.getId(), normalizedReason, now)
        );

        eventPublisher.publishEvent(
                new OrganizationVerificationEmailSender.Result(organization.getEmailNormalized(), OrganizationVerificationState.REVOKED)
        );

        if (!durableNotices && !cancelledActivityIds.isEmpty()) {

            eventPublisher.publishEvent(
                    new OrganizationActivitiesCancelledEvent(accountId, cancelledActivityIds, now)
            );
        }

        return cancelledActivityIds.size();
    }


    private Account requireAdmin(String adminEmail) {

        return accountRepository
                .findByEmailNormalized(
                        EmailAddressNormalizer.normalize(adminEmail)
                )
                .filter(account ->
                        account.getAccountType() == AccountType.ADMIN
                                && account.isEligibleForAccess()
                )
                .orElseThrow(() -> new AccessDeniedException(
                        "Se requiere una cuenta ADMIN activa."
                ));
    }

    private Account requireOrganizationForUpdate(UUID accountId) {

        Account account = accountRepository
                .findByIdForUpdate(accountId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "La organización solicitada no existe."
                ));

        if (account.getAccountType() != AccountType.ORGANIZATION) {

            throw new IllegalArgumentException(
                    "La cuenta no corresponde a una organización."
            );
        }

        return account;
    }

    private String validateReason(String reason) {

        if (reason == null || reason.isBlank()
                || reason.strip().length() > 500) {

            throw new IllegalArgumentException(
                    "El motivo es obligatorio y no puede superar los 500 caracteres."
            );
        }

        return reason.strip();
    }
}
