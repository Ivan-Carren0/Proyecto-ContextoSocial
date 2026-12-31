package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.SavedActivity;
import cl.entrenos.activity.domain.SavedActivityId;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.SavedActivityRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class SavedActivityService {

    private final AccountRepository accountRepository;
    private final ActivityRepository activityRepository;
    private final SavedActivityRepository savedActivityRepository;

    public SavedActivityService(AccountRepository accountRepository,
                                ActivityRepository activityRepository,
                                SavedActivityRepository savedActivityRepository) {
        this.accountRepository = accountRepository;
        this.activityRepository = activityRepository;
        this.savedActivityRepository = savedActivityRepository;
    }

    @Transactional
    public void saveActivity(String authenticatedEmail, UUID activityId) {
        Account person = requireActivePerson(authenticatedEmail, true);
        Activity activity = activityRepository.findByIdAndStatus(activityId, ActivityStatus.PUBLISHED)
                .orElseThrow(ActivityNotFoundException::new);
        SavedActivityId savedActivityId = new SavedActivityId(person.getId(), activity.getId());
        if (!savedActivityRepository.existsById(savedActivityId)) {
            savedActivityRepository.saveAndFlush(new SavedActivity(person, activity));
        }
    }

    @Transactional
    public void removeSavedActivity(String authenticatedEmail, UUID activityId) {
        Account person = requireActivePerson(authenticatedEmail, true);
        activityRepository.findById(activityId).orElseThrow(ActivityNotFoundException::new);
        savedActivityRepository.deleteById(new SavedActivityId(person.getId(), activityId));
    }

    @Transactional(readOnly = true)
    public List<SavedActivityView> getOwnSavedActivities(String authenticatedEmail) {
        Account person = requireActivePerson(authenticatedEmail, false);
        return savedActivityRepository.findAllForPerson(person.getId()).stream()
                .map(SavedActivity::getActivity)
                .map(SavedActivityView::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public boolean canManageSavedActivities(String authenticatedEmail) {
        return findEligiblePerson(authenticatedEmail).isPresent();
    }

    @Transactional(readOnly = true)
    public boolean isSavedByEligiblePerson(String authenticatedEmail, UUID activityId) {
        return findEligiblePerson(authenticatedEmail)
                .map(person -> savedActivityRepository.existsById(
                        new SavedActivityId(person.getId(), activityId)))
                .orElse(false);
    }

    private Optional<Account> findEligiblePerson(String authenticatedEmail) {
        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            return Optional.empty();
        }
        String normalizedEmail = EmailAddressNormalizer.normalize(authenticatedEmail);
        return accountRepository.findByEmailNormalized(normalizedEmail).filter(SavedActivityService::isEligiblePerson);
    }

    private Account requireActivePerson(String authenticatedEmail, boolean lockForMutation) {
        String normalizedEmail = EmailAddressNormalizer.normalize(authenticatedEmail);
        Account candidate = accountRepository.findByEmailNormalized(normalizedEmail)
                .orElseThrow(SavedActivityService::accessDenied);
        Account account = lockForMutation
                ? accountRepository.findByIdForUpdate(candidate.getId())
                .orElseThrow(SavedActivityService::accessDenied)
                : candidate;
        if (!isEligiblePerson(account)) {
            throw accessDenied();
        }
        return account;
    }

    private static boolean isEligiblePerson(Account account) {
        return account.getAccountType() == AccountType.PERSON
                && account.getStatus() == AccountStatus.ACTIVE
                && account.isEmailVerified()
                && account.isAdminApproved();
    }

    private static AccessDeniedException accessDenied() {
        return new AccessDeniedException("Solo una persona con cuenta activa puede gestionar sus actividades guardadas.");
    }
}
