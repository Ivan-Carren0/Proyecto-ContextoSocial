package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityCancellationNoticeDispatcher;
import cl.entrenos.messaging.service.ConversationMessageCleanupService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/internal/jobs")
@ConditionalOnProperty(
        prefix = "entrenos.jobs.activity-cancellation-dispatch",
        name = "enabled",
        havingValue = "true")
public class ActivityCancellationNoticeDispatchController {
    static final String TOKEN_HEADER = HttpHeaders.AUTHORIZATION;
    private static final String BEARER_PREFIX = "Bearer ";

    private final ActivityCancellationNoticeDispatcher dispatcher;
    private final ConversationMessageCleanupService messageCleanupService;
    private final String expectedToken;

    public ActivityCancellationNoticeDispatchController(
            ActivityCancellationNoticeDispatcher dispatcher,
            ConversationMessageCleanupService messageCleanupService,
            @Value("${entrenos.jobs.activity-cancellation-dispatch.token:}") String expectedToken) {
        if (expectedToken == null || expectedToken.isBlank()) {
            throw new IllegalStateException(
                    "El activador de avisos requiere un token cuando está habilitado.");
        }
        this.dispatcher = dispatcher;
        this.messageCleanupService = messageCleanupService;
        this.expectedToken = expectedToken;
    }

    @PostMapping("/activity-cancellation-notices")
    public ResponseEntity<?> dispatch(
            @RequestHeader(value = TOKEN_HEADER, required = false) String suppliedToken) {
        if (!hasValidToken(suppliedToken)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new DispatchError("JOB_TOKEN_REQUIRED", "La solicitud de despacho no está autorizada."));
        }
        ActivityCancellationNoticeDispatcher.DispatchResult noticeResult;
        try {
            noticeResult = dispatcher.dispatchOneBatch();
        } catch (RuntimeException dispatchFailure) {
            try {
                messageCleanupService.deleteExpiredBatch();
            } catch (RuntimeException cleanupFailure) {
                dispatchFailure.addSuppressed(cleanupFailure);
            }
            throw dispatchFailure;
        }
        int messagesPurged = messageCleanupService.deleteExpiredBatch();
        return ResponseEntity.ok(new JobDispatchResult(
                noticeResult.claimed(),
                noticeResult.sent(),
                noticeResult.retried(),
                noticeResult.redacted(),
                messagesPurged));
    }

    private boolean hasValidToken(String suppliedToken) {
        if (expectedToken == null || expectedToken.isBlank()
                || suppliedToken == null
                || suppliedToken.length() <= BEARER_PREFIX.length()
                || !suppliedToken.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return false;
        }
        String bearerToken = suppliedToken.substring(BEARER_PREFIX.length());
        if (bearerToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedToken.getBytes(StandardCharsets.UTF_8),
                bearerToken.getBytes(StandardCharsets.UTF_8));
    }

    public record DispatchError(String code, String message) {
    }

    public record JobDispatchResult(
            int claimed,
            int sent,
            int retried,
            int redacted,
            int messagesPurged) {
    }
}
