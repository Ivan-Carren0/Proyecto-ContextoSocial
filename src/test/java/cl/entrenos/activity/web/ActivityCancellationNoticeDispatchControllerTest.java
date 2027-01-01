package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityCancellationNoticeDispatcher;
import cl.entrenos.messaging.service.ConversationMessageCleanupService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ActivityCancellationNoticeDispatchControllerTest {

    @Test
    void unexpectedDispatcherFailureStillAttemptsCleanupAndRemainsVisible() {
        ActivityCancellationNoticeDispatcher dispatcher = mock(ActivityCancellationNoticeDispatcher.class);
        ConversationMessageCleanupService cleanupService = mock(ConversationMessageCleanupService.class);
        IllegalStateException dispatchFailure = new IllegalStateException("fallo inesperado del dispatcher");
        IllegalArgumentException cleanupFailure = new IllegalArgumentException("fallo de limpieza");
        when(dispatcher.dispatchOneBatch()).thenThrow(dispatchFailure);
        when(cleanupService.deleteExpiredBatch()).thenThrow(cleanupFailure);
        ActivityCancellationNoticeDispatchController controller =
                new ActivityCancellationNoticeDispatchController(dispatcher, cleanupService, "secreto-de-prueba");

        assertThatThrownBy(() -> controller.dispatch("Bearer secreto-de-prueba"))
                .isSameAs(dispatchFailure)
                .satisfies(failure -> org.assertj.core.api.Assertions.assertThat(failure.getSuppressed())
                        .containsExactly(cleanupFailure));
        verify(cleanupService).deleteExpiredBatch();
    }
}
