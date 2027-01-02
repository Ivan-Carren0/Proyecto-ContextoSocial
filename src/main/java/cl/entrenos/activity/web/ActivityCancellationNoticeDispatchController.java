package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityCancellationNoticeDispatcher;
import cl.entrenos.emergency.service.EmergencyAlertDeliveryDispatcher;
import cl.entrenos.jobs.DispatchBudget;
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
import java.time.Duration;

@RestController
@RequestMapping("/internal/jobs")
@ConditionalOnProperty(
        prefix = "entrenos.jobs.activity-cancellation-dispatch",
        name = "enabled",
        havingValue = "true")
public class ActivityCancellationNoticeDispatchController {
    private static final Duration ACTIVITY_DISPATCH_BUDGET = Duration.ofSeconds(200);
    private static final Duration EMERGENCY_DISPATCH_BUDGET = Duration.ofSeconds(55);
    static final String TOKEN_HEADER = HttpHeaders.AUTHORIZATION;
    private static final String BEARER_PREFIX = "Bearer ";

    private final ActivityCancellationNoticeDispatcher dispatcher;
    private final ConversationMessageCleanupService messageCleanupService;
    private final EmergencyAlertDeliveryDispatcher emergencyDispatcher;
    private final String expectedToken;

    public ActivityCancellationNoticeDispatchController(
            ActivityCancellationNoticeDispatcher dispatcher,
            ConversationMessageCleanupService messageCleanupService,
            EmergencyAlertDeliveryDispatcher emergencyDispatcher,
            @Value("${entrenos.jobs.activity-cancellation-dispatch.token:}") String expectedToken) {
        if (expectedToken == null || expectedToken.isBlank()) {
            throw new IllegalStateException(
                    "El activador de avisos requiere un token cuando está habilitado.");
        }
        this.dispatcher = dispatcher;
        this.messageCleanupService = messageCleanupService;
        this.emergencyDispatcher = emergencyDispatcher;
        this.expectedToken = expectedToken;
    }

    @PostMapping("/activity-cancellation-notices")
    public ResponseEntity<?> dispatch(
            @RequestHeader(value = TOKEN_HEADER, required = false) String suppliedToken) {
        if (!hasValidToken(suppliedToken)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new DispatchError("JOB_TOKEN_REQUIRED", "La solicitud de despacho no está autorizada."));
        }
        ActivityCancellationNoticeDispatcher.DispatchResult noticeResult = null;
        int messagesPurged = 0;
        RuntimeException failure = null;

        try {
            noticeResult = dispatcher.dispatchOneBatch(DispatchBudget.forDuration(ACTIVITY_DISPATCH_BUDGET));
        } catch (RuntimeException activityFailure) {
            failure = activityFailure;
        }
        try {
            emergencyDispatcher.dispatchDueBatch(DispatchBudget.forDuration(EMERGENCY_DISPATCH_BUDGET));
        } catch (RuntimeException emergencyFailure) {
            failure = appendFailure(failure, emergencyFailure);
        }
        try {
            messagesPurged = messageCleanupService.deleteExpiredBatch();
        } catch (RuntimeException cleanupFailure) {
            failure = appendFailure(failure, cleanupFailure);
        }

        if (failure != null) {
            throw failure;
        }
        return ResponseEntity.ok(new JobDispatchResult(
                noticeResult.claimed(),
                noticeResult.sent(),
                noticeResult.retried(),
                noticeResult.redacted(),
                messagesPurged));
    }

    private RuntimeException appendFailure(RuntimeException primary, RuntimeException additional) {
        if (primary == null) {
            return additional;
        }
        if (primary != additional) {
            primary.addSuppressed(additional);
        }
        return primary;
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
