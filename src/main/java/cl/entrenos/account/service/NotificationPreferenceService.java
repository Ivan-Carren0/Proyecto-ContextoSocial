package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.NotificationPreference;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.NotificationPreferenceRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
public class NotificationPreferenceService {

    private final AccountRepository accountRepository;

    private final NotificationPreferenceRepository
            preferenceRepository;

    private final Clock clock;

    public NotificationPreferenceService(
            AccountRepository accountRepository,
            NotificationPreferenceRepository preferenceRepository,
            Clock clock
    ) {

        this.accountRepository = accountRepository;
        this.preferenceRepository = preferenceRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public NotificationPreferenceView getPreferences(
            String authenticatedEmail
    ) {

        Account person = requirePerson(authenticatedEmail);

        return preferenceRepository
                .findById(person.getId())
                .map(this::toView)
                .orElseGet(() ->
                        new NotificationPreferenceView(
                                false,
                                false
                        )
                );
    }

    @Transactional
    public NotificationPreferenceView updateEventReminder(
            String authenticatedEmail,
            Boolean enabled
    ) {

        if (enabled == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Indica si deseas activar los recordatorios."
            );
        }

        Account person = requirePerson(authenticatedEmail);

        Account lockedPerson = accountRepository
                .findByIdForUpdate(person.getId())
                .filter(this::isEligiblePerson)
                .orElseThrow(this::forbidden);

        OffsetDateTime now = OffsetDateTime.ofInstant(
                clock.instant(),
                ZoneOffset.UTC
        );

        NotificationPreference preference =
                preferenceRepository
                        .findByPersonIdForUpdate(
                                lockedPerson.getId()
                        )
                        .orElseGet(() ->
                                new NotificationPreference(
                                        lockedPerson,
                                        now
                                )
                        );

        preference.updateEventReminder(enabled, now);

        NotificationPreference saved =
                preferenceRepository.saveAndFlush(
                        preference
                );

        return toView(saved);
    }

    private Account requirePerson(String email) {

        String normalizedEmail =
                EmailAddressNormalizer.normalize(email);

        if (normalizedEmail.isBlank()) {
            throw forbidden();
        }

        return accountRepository
                .findByEmailNormalized(normalizedEmail)
                .filter(this::isEligiblePerson)
                .orElseThrow(this::forbidden);
    }

    private boolean isEligiblePerson(Account account) {

        return account != null
                && account.getAccountType() == AccountType.PERSON
                && account.isEligibleForAccess();
    }

    private NotificationPreferenceView toView(
            NotificationPreference preference
    ) {

        return new NotificationPreferenceView(
                preference.isEventReminderEnabled(),
                preference.isNearbyEnabled()
        );
    }

    private ResponseStatusException forbidden() {

        return new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Se requiere una cuenta personal activa."
        );
    }

    public record NotificationPreferenceView(
            boolean eventReminderEnabled,
            boolean nearbyEnabled
    ) {
    }
}