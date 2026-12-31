package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.PersonProfileRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActivityParticipantPrivacyService {

    private final AccountRepository accountRepository;
    private final PersonProfileRepository profileRepository;

    public ActivityParticipantPrivacyService(AccountRepository accountRepository,
                                             PersonProfileRepository profileRepository) {
        this.accountRepository = accountRepository;
        this.profileRepository = profileRepository;
    }

    @Transactional(readOnly = true)
    public ActivityParticipantPrivacyView getOwnPreferences(String authenticatedEmail) {
        PersonProfile profile = requireOwnPersonProfile(authenticatedEmail);
        return toView(profile);
    }

    @Transactional
    public ActivityParticipantPrivacyView updateOwnPreferences(String authenticatedEmail,
                                                               boolean showPhotoInActivity,
                                                               boolean showInterestsInActivity) {
        PersonProfile profile = requireOwnPersonProfile(authenticatedEmail);
        profile.updateActivityPrivacyPreferences(showPhotoInActivity, showInterestsInActivity);
        profileRepository.saveAndFlush(profile);
        return toView(profile);
    }

    private PersonProfile requireOwnPersonProfile(String authenticatedEmail) {
        String normalizedEmail = EmailAddressNormalizer.normalize(authenticatedEmail);
        Account account = accountRepository.findByEmailNormalized(normalizedEmail)
                .filter(candidate -> candidate.getAccountType() == AccountType.PERSON
                        && candidate.isEligibleForAccess())
                .orElseThrow(() -> new AccessDeniedException(
                        "Solo una persona con cuenta activa puede cambiar estas preferencias."));
        return profileRepository.findById(account.getId())
                .orElseThrow(() -> new AccessDeniedException(
                        "La cuenta no tiene un perfil personal disponible."));
    }

    private static ActivityParticipantPrivacyView toView(PersonProfile profile) {
        return new ActivityParticipantPrivacyView(
                profile.isShowPhotoInActivity(), profile.isShowInterestsInActivity());
    }
}
