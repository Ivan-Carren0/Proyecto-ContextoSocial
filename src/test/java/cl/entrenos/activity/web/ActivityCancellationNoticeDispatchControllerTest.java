package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityCancellationNoticeDispatcher;
import cl.entrenos.emergency.service.EmergencyAlertDeliveryDispatcher;
import cl.entrenos.jobs.DispatchBudget;
import cl.entrenos.messaging.service.ConversationMessageCleanupService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ActivityCancellationNoticeDispatchControllerTest {

    @Test
    void activityDispatcherFailureDoesNotPreventEmergencyDispatchOrCleanup() {
        ActivityCancellationNoticeDispatcher dispatcher = mock(ActivityCancellationNoticeDispatcher.class);
        ConversationMessageCleanupService cleanupService = mock(ConversationMessageCleanupService.class);
        EmergencyAlertDeliveryDispatcher emergencyDispatcher = mock(EmergencyAlertDeliveryDispatcher.class);
        IllegalStateException activityFailure = new IllegalStateException("fallo del dispatcher de actividades");
        when(dispatcher.dispatchOneBatch(any(DispatchBudget.class))).thenThrow(activityFailure);
        ActivityCancellationNoticeDispatchController controller = controller(
                dispatcher, cleanupService, emergencyDispatcher);

        assertThatThrownBy(() -> controller.dispatch("Bearer secreto-de-prueba"))
                .isSameAs(activityFailure);

        verify(dispatcher).dispatchOneBatch(any(DispatchBudget.class));
        verify(emergencyDispatcher).dispatchDueBatch(any(DispatchBudget.class));
        verify(cleanupService).deleteExpiredBatch();
    }

    @Test
    void emergencyDispatcherFailureDoesNotPreventCleanup() {
        ActivityCancellationNoticeDispatcher dispatcher = mock(ActivityCancellationNoticeDispatcher.class);
        ConversationMessageCleanupService cleanupService = mock(ConversationMessageCleanupService.class);
        EmergencyAlertDeliveryDispatcher emergencyDispatcher = mock(EmergencyAlertDeliveryDispatcher.class);
        IllegalStateException emergencyFailure = new IllegalStateException("fallo del dispatcher SOS");
        when(dispatcher.dispatchOneBatch(any(DispatchBudget.class)))
                .thenReturn(new ActivityCancellationNoticeDispatcher.DispatchResult(1, 1, 0, 0));
        when(emergencyDispatcher.dispatchDueBatch(any(DispatchBudget.class))).thenThrow(emergencyFailure);
        ActivityCancellationNoticeDispatchController controller = controller(
                dispatcher, cleanupService, emergencyDispatcher);

        assertThatThrownBy(() -> controller.dispatch("Bearer secreto-de-prueba"))
                .isSameAs(emergencyFailure);

        verify(cleanupService).deleteExpiredBatch();
    }

    @Test
    void allTasksAreAttemptedAndAdditionalFailuresRemainSuppressed() {
        ActivityCancellationNoticeDispatcher dispatcher = mock(ActivityCancellationNoticeDispatcher.class);
        ConversationMessageCleanupService cleanupService = mock(ConversationMessageCleanupService.class);
        EmergencyAlertDeliveryDispatcher emergencyDispatcher = mock(EmergencyAlertDeliveryDispatcher.class);
        IllegalStateException activityFailure = new IllegalStateException("fallo actividades");
        IllegalArgumentException emergencyFailure = new IllegalArgumentException("fallo SOS");
        IllegalStateException cleanupFailure = new IllegalStateException("fallo limpieza");
        when(dispatcher.dispatchOneBatch(any(DispatchBudget.class))).thenThrow(activityFailure);
        when(emergencyDispatcher.dispatchDueBatch(any(DispatchBudget.class))).thenThrow(emergencyFailure);
        when(cleanupService.deleteExpiredBatch()).thenThrow(cleanupFailure);
        ActivityCancellationNoticeDispatchController controller = controller(
                dispatcher, cleanupService, emergencyDispatcher);

        assertThatThrownBy(() -> controller.dispatch("Bearer secreto-de-prueba"))
                .isSameAs(activityFailure)
                .satisfies(failure -> assertThat(failure.getSuppressed())
                        .containsExactly(emergencyFailure, cleanupFailure));

        verify(dispatcher).dispatchOneBatch(any(DispatchBudget.class));
        verify(emergencyDispatcher).dispatchDueBatch(any(DispatchBudget.class));
        verify(cleanupService).deleteExpiredBatch();
    }

    @Test
    void invalidOrMissingTokenDoesNotStartAnyTask() {
        ActivityCancellationNoticeDispatcher dispatcher = mock(ActivityCancellationNoticeDispatcher.class);
        ConversationMessageCleanupService cleanupService = mock(ConversationMessageCleanupService.class);
        EmergencyAlertDeliveryDispatcher emergencyDispatcher = mock(EmergencyAlertDeliveryDispatcher.class);
        ActivityCancellationNoticeDispatchController controller = controller(
                dispatcher, cleanupService, emergencyDispatcher);

        assertThat(controller.dispatch(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.dispatch("Bearer incorrecto").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        verifyNoInteractions(dispatcher, emergencyDispatcher, cleanupService);
    }

    @Test
    void successfulDispatchPreservesTheJobResponseContract() {
        ActivityCancellationNoticeDispatcher dispatcher = mock(ActivityCancellationNoticeDispatcher.class);
        ConversationMessageCleanupService cleanupService = mock(ConversationMessageCleanupService.class);
        EmergencyAlertDeliveryDispatcher emergencyDispatcher = mock(EmergencyAlertDeliveryDispatcher.class);
        when(dispatcher.dispatchOneBatch(any(DispatchBudget.class)))
                .thenReturn(new ActivityCancellationNoticeDispatcher.DispatchResult(4, 3, 1, 2));
        when(emergencyDispatcher.dispatchDueBatch(any(DispatchBudget.class)))
                .thenReturn(new EmergencyAlertDeliveryDispatcher.DispatchResult(2, 2, 0, 0));
        when(cleanupService.deleteExpiredBatch()).thenReturn(7);
        ActivityCancellationNoticeDispatchController controller = controller(
                dispatcher, cleanupService, emergencyDispatcher);

        var response = controller.dispatch("Bearer secreto-de-prueba");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(
                new ActivityCancellationNoticeDispatchController.JobDispatchResult(4, 3, 1, 2, 7));
    }

    private ActivityCancellationNoticeDispatchController controller(
            ActivityCancellationNoticeDispatcher dispatcher,
            ConversationMessageCleanupService cleanupService,
            EmergencyAlertDeliveryDispatcher emergencyDispatcher) {
        return new ActivityCancellationNoticeDispatchController(
                dispatcher, cleanupService, emergencyDispatcher, "secreto-de-prueba");
    }
}
