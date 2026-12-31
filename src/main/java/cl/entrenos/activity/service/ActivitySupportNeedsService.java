package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.ActivitySupportNeedsRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class ActivitySupportNeedsService {

    private final AccountRepository accountRepository;
    private final ActivityRepository activityRepository;
    private final ActivityEnrollmentRepository enrollmentRepository;
    private final ActivitySupportNeedsRepository supportNeedsRepository;
    private final OrganizationProfileRepository organizationRepository;
    private final SupportNeedsAccessPolicy accessPolicy;
    private final Clock clock;

    public ActivitySupportNeedsService(
            AccountRepository accountRepository,
            ActivityRepository activityRepository,
            ActivityEnrollmentRepository enrollmentRepository,
            ActivitySupportNeedsRepository supportNeedsRepository,
            OrganizationProfileRepository organizationRepository,
            SupportNeedsAccessPolicy accessPolicy,
            Clock clock) {

        this.accountRepository = accountRepository;
        this.activityRepository = activityRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.supportNeedsRepository = supportNeedsRepository;
        this.organizationRepository = organizationRepository;
        this.accessPolicy = accessPolicy;
        this.clock = clock;
    }

    public boolean canOpen(String email, UUID activityId) {
        Optional<Account> account = findEligibleAccount(email);

        if (account.isEmpty()) {
            return false;
        }

        Optional<Activity> activity =
                activityRepository.findById(activityId);

        if (activity.isEmpty()) {
            return false;
        }

        OffsetDateTime now = OffsetDateTime.now(clock);

        return isCurrentActivity(activity.get(), now)
                && (isOrganizer(account.get(), activity.get())
                || findOwnEnrollment(account.get(), activityId, now)
                .isPresent());
    }

    public SupportNeedsPage getPage(
            String email, UUID activityId) {

        Account requester = requireEligibleAccount(email);
        Activity activity = requireActivity(activityId);
        OffsetDateTime now = OffsetDateTime.now(clock);

        Optional<ActivityEnrollment> ownEnrollment =
                findOwnEnrollment(requester, activityId, now);

        boolean organizer = isCurrentActivity(activity, now)
                && isOrganizer(requester, activity);

        if (ownEnrollment.isEmpty() && !organizer) {
            throw accessDenied();
        }

        ConsentView consent = ownEnrollment
                .map(this::toConsentView)
                .orElse(null);

        List<ParticipantSupportNeeds> participants = organizer
                ? findSharedSupportNeeds(requester, activityId, now)
                : List.of();

        return new SupportNeedsPage(
                activity.getId(),
                activity.getTitle(),
                consent,
                organizer,
                participants,
                textSizeClass(requester));
    }

    public ConsentView getOwnConsent(
            String email, UUID activityId) {

        Account requester = requireEligibleAccount(email);
        requireActivity(activityId);

        ActivityEnrollment enrollment =
                findOwnEnrollment(requester, activityId,
                        OffsetDateTime.now(clock))
                        .orElseThrow(
                                ActivitySupportNeedsService::accessDenied);

        return toConsentView(enrollment);
    }

    @Transactional
    public ConsentStatus changeConsent(
            String email,
            UUID activityId,
            boolean shareSupportNeeds) {

        Account requester = requireEligibleAccount(email);

        activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(ActivityNotFoundException::new);

        OffsetDateTime now = OffsetDateTime.now(clock);

        ActivityEnrollment enrollment =
                findOwnEnrollment(requester, activityId, now)
                        .orElseThrow(
                                ActivitySupportNeedsService::accessDenied);

        enrollment.changeSupportNeedsConsent(
                shareSupportNeeds, now);

        enrollmentRepository.saveAndFlush(enrollment);

        return new ConsentStatus(
                enrollment.isShareSupportNeeds());
    }

    public List<ParticipantSupportNeeds> getOrganizerSupportNeeds(
            String email, UUID activityId) {

        Account requester = requireEligibleAccount(email);
        Activity activity = requireActivity(activityId);

        OffsetDateTime now = OffsetDateTime.now(clock);

        if (!isCurrentActivity(activity, now)
                || !isOrganizer(requester, activity)) {
            throw accessDenied();
        }

        return findSharedSupportNeeds(
                requester, activityId, now);
    }

    private List<ParticipantSupportNeeds> findSharedSupportNeeds(
            Account requester,
            UUID activityId,
            OffsetDateTime now) {

        boolean verifiedOrganization =
                isVerifiedOrganization(requester);

        return supportNeedsRepository
                .findConsentingParticipants(activityId)
                .stream()
                .filter(enrollment ->
                        accessPolicy.canViewSupportNeeds(
                                requester,
                                enrollment,
                                enrollment.isShareSupportNeeds(),
                                verifiedOrganization,
                                now))
                .map(enrollment ->
                        enrollment.getPerson().getPersonProfile())
                .filter(profile -> profile != null
                        && profile.getSupportNeeds() != null
                        && !profile.getSupportNeeds().isBlank())
                .map(profile -> new ParticipantSupportNeeds(
                        profile.getDisplayName(),
                        profile.getSupportNeeds()))
                .toList();
    }

    private Optional<ActivityEnrollment> findOwnEnrollment(
            Account requester,
            UUID activityId,
            OffsetDateTime now) {

        if (requester.getAccountType() != AccountType.PERSON) {
            return Optional.empty();
        }

        return enrollmentRepository
                .findByPerson_IdAndActivity_Id(
                        requester.getId(), activityId)
                .filter(enrollment ->
                        accessPolicy.canChangeConsent(
                                requester, enrollment, now));
    }

    private Optional<Account> findEligibleAccount(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }

        return accountRepository
                .findByEmailNormalized(
                        EmailAddressNormalizer.normalize(email))
                .filter(Account::isEligibleForAccess);
    }

    private Account requireEligibleAccount(String email) {
        return findEligibleAccount(email)
                .orElseThrow(
                        ActivitySupportNeedsService::accessDenied);
    }

    private Activity requireActivity(UUID activityId) {
        return activityRepository.findById(activityId)
                .orElseThrow(ActivityNotFoundException::new);
    }

    private boolean isOrganizer(Account requester, Activity activity) {
        if (!requester.getId().equals(
                activity.getCreator().getId())) {
            return false;
        }

        return requester.getAccountType() == AccountType.PERSON
                || isVerifiedOrganization(requester);
    }

    private boolean isVerifiedOrganization(Account account) {
        return account.getAccountType() == AccountType.ORGANIZATION
                && organizationRepository
                .existsByAccountIdAndVerificationState(
                        account.getId(),
                        OrganizationVerificationState.VERIFIED);
    }

    private boolean isCurrentActivity(
            Activity activity, OffsetDateTime now) {

        return activity.getStatus() == ActivityStatus.PUBLISHED
                && now.isBefore(activity.getStartsAt()
                .plusMinutes(activity.getDurationMinutes()));
    }

    private ConsentView toConsentView(
            ActivityEnrollment enrollment) {

        PersonProfile profile =
                enrollment.getPerson().getPersonProfile();

        return new ConsentView(
                enrollment.isShareSupportNeeds(),
                profile == null ? null : profile.getSupportNeeds());
    }

    private String textSizeClass(Account account) {
        PersonProfile profile = account.getPersonProfile();

        TextSize size = profile == null
                || profile.getTextSize() == null
                ? TextSize.STANDARD
                : profile.getTextSize();

        return "text-size-"
                + size.name().toLowerCase(Locale.ROOT);
    }

    private static AccessDeniedException accessDenied() {
        return new AccessDeniedException(
                "No tienes autorización para acceder a estas necesidades de apoyo.");
    }

    public record ConsentStatus(boolean shareSupportNeeds) {
    }

    public record ConsentView(
            boolean shareSupportNeeds,
            String supportNeeds) {

        @Override
        public String toString() {
            return "ConsentView[redacted]";
        }
    }

    public record ParticipantSupportNeeds(
            String displayName,
            String supportNeeds) {

        @Override
        public String toString() {
            return "ParticipantSupportNeeds[redacted]";
        }
    }

    public record SupportNeedsPage(
            UUID activityId,
            String activityTitle,
            ConsentView consent,
            boolean organizer,
            List<ParticipantSupportNeeds> participants,
            String textSizeClass) {
    }
}