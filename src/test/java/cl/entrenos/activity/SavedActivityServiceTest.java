package cl.entrenos.activity;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.SavedActivity;
import cl.entrenos.activity.domain.SavedActivityId;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.SavedActivityRepository;
import cl.entrenos.activity.service.ActivityNotFoundException;
import cl.entrenos.activity.service.SavedActivityService;
import cl.entrenos.activity.service.SavedActivityView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SavedActivityServiceTest {

    @Mock private AccountRepository accountRepository;
    @Mock private ActivityRepository activityRepository;
    @Mock private SavedActivityRepository savedActivityRepository;
    @InjectMocks private SavedActivityService savedActivityService;

    @Test
    void activePersonCanSaveAnActivityIdempotentlyWithoutChangingCapacityOrStatus() {
        Account person = activePerson("persona@ejemplo.cl");
        Activity activity = activity(person);
        SavedActivityId id = new SavedActivityId(person.getId(), activity.getId());
        when(accountRepository.findByEmailNormalized(person.getEmailNormalized())).thenReturn(Optional.of(person));
        when(accountRepository.findByIdForUpdate(person.getId())).thenReturn(Optional.of(person));
        when(activityRepository.findByIdAndStatus(activity.getId(), ActivityStatus.PUBLISHED))
                .thenReturn(Optional.of(activity));
        when(savedActivityRepository.existsById(id)).thenReturn(false, true);

        savedActivityService.saveActivity("PERSONA@EJEMPLO.CL", activity.getId());
        savedActivityService.saveActivity(person.getEmailNormalized(), activity.getId());

        ArgumentCaptor<SavedActivity> savedCaptor = ArgumentCaptor.forClass(SavedActivity.class);
        verify(savedActivityRepository).saveAndFlush(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getId()).isEqualTo(id);
        assertThat(savedCaptor.getValue().getPerson()).isSameAs(person);
        assertThat(savedCaptor.getValue().getActivity()).isSameAs(activity);
        assertThat(activity.getCapacity()).isEqualTo(8);
        assertThat(activity.getStatus()).isEqualTo(ActivityStatus.PUBLISHED);
    }

    @Test
    void removingTheSameSavedActivityRepeatedlyIsIdempotentAndScopedToTheSessionPerson() {
        Account person = activePerson("persona@ejemplo.cl");
        Activity activity = activity(person);
        UUID activityId = activity.getId();
        when(accountRepository.findByEmailNormalized(person.getEmailNormalized())).thenReturn(Optional.of(person));
        when(accountRepository.findByIdForUpdate(person.getId())).thenReturn(Optional.of(person));
        when(activityRepository.findById(activityId)).thenReturn(Optional.of(activity));

        savedActivityService.removeSavedActivity(person.getEmailNormalized(), activityId);
        savedActivityService.removeSavedActivity(person.getEmailNormalized(), activityId);

        verify(savedActivityRepository, org.mockito.Mockito.times(2))
                .deleteById(new SavedActivityId(person.getId(), activityId));
    }

    @Test
    void removingAnUnknownActivityReturnsNotFound() {
        Account person = activePerson("persona@ejemplo.cl");
        UUID activityId = UUID.randomUUID();
        when(accountRepository.findByEmailNormalized(person.getEmailNormalized())).thenReturn(Optional.of(person));
        when(accountRepository.findByIdForUpdate(person.getId())).thenReturn(Optional.of(person));
        when(activityRepository.findById(activityId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> savedActivityService.removeSavedActivity(person.getEmailNormalized(), activityId))
                .isInstanceOf(ActivityNotFoundException.class);
        verify(savedActivityRepository, never()).deleteById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void savedActivityListIsQueriedOnlyForTheAuthenticatedPerson() {
        Account person = activePerson("persona@ejemplo.cl");
        Activity activity = activity(person);
        SavedActivity savedActivity = new SavedActivity(person, activity);
        when(accountRepository.findByEmailNormalized(person.getEmailNormalized())).thenReturn(Optional.of(person));
        when(savedActivityRepository.findAllForPerson(person.getId())).thenReturn(List.of(savedActivity));

        List<SavedActivityView> result = savedActivityService.getOwnSavedActivities(person.getEmailNormalized());

        assertThat(result).containsExactly(SavedActivityView.from(activity));
        verify(savedActivityRepository).findAllForPerson(person.getId());
    }

    @Test
    void organizationsAndAdministratorsCannotManageSavedActivities() {
        Account organization = mock(Account.class);
        when(organization.getAccountType()).thenReturn(AccountType.ORGANIZATION);
        Account admin = Account.initialAdmin("admin@ejemplo.cl", "hash", OffsetDateTime.now());
        when(accountRepository.findByEmailNormalized("organizacion@ejemplo.cl")).thenReturn(Optional.of(organization));
        when(accountRepository.findByEmailNormalized(admin.getEmailNormalized())).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> savedActivityService.getOwnSavedActivities("organizacion@ejemplo.cl"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> savedActivityService.getOwnSavedActivities(admin.getEmailNormalized()))
                .isInstanceOf(AccessDeniedException.class);
        verify(savedActivityRepository, never()).findAllForPerson(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void inactivePersonCannotManageSavedActivities() {
        Account pending = Account.pendingPerson("pendiente@ejemplo.cl", "hash", OffsetDateTime.now());
        when(accountRepository.findByEmailNormalized(pending.getEmailNormalized())).thenReturn(Optional.of(pending));
        when(accountRepository.findByIdForUpdate(pending.getId())).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> savedActivityService.removeSavedActivity(pending.getEmailNormalized(), UUID.randomUUID()))
                .isInstanceOf(AccessDeniedException.class);
        verify(savedActivityRepository, never()).deleteById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void savingAnUnknownActivityReturnsNotFound() {
        Account person = activePerson("persona@ejemplo.cl");
        UUID activityId = UUID.randomUUID();
        when(accountRepository.findByEmailNormalized(person.getEmailNormalized())).thenReturn(Optional.of(person));
        when(accountRepository.findByIdForUpdate(person.getId())).thenReturn(Optional.of(person));
        when(activityRepository.findByIdAndStatus(activityId, ActivityStatus.PUBLISHED)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> savedActivityService.saveActivity(person.getEmailNormalized(), activityId))
                .isInstanceOf(ActivityNotFoundException.class);
        verify(savedActivityRepository, never()).save(org.mockito.ArgumentMatchers.any(SavedActivity.class));
    }

    private static Account activePerson(String email) {
        OffsetDateTime now = OffsetDateTime.now();
        Account account = Account.pendingPerson(email, "hash", now);
        account.applyAdminDecision(ReviewDecision.APPROVE, now);
        account.markEmailVerified(now);
        return account;
    }

    private static Activity activity(Account creator) {
        OffsetDateTime now = OffsetDateTime.now();
        return new Activity(creator, "Actividad comunitaria", "Socialización", null, now.plusDays(2),
                60, 8, "Centro comunitario", Set.of(), now);
    }
}
