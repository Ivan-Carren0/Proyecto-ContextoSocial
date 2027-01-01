package cl.entrenos.messaging.service;

import org.springframework.http.HttpStatus;

public final class ConversationException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Long retryAfterSeconds;

    private ConversationException(HttpStatus status, String code, Long retryAfterSeconds) {
        super(code);
        this.status = status;
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public static ConversationException invalidRequest() {
        return new ConversationException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", null);
    }

    public static ConversationException ineligibleAccount() {
        return new ConversationException(HttpStatus.FORBIDDEN, "ACCOUNT_NOT_ELIGIBLE", null);
    }

    public static ConversationException notFound() {
        return new ConversationException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", null);
    }

    public static ConversationException unavailable() {
        return new ConversationException(HttpStatus.CONFLICT, "CONVERSATION_NOT_SENDABLE", null);
    }

    public static ConversationException rateLimited(long retryAfterSeconds) {
        return new ConversationException(
                HttpStatus.TOO_MANY_REQUESTS,
                "MESSAGE_RATE_LIMITED",
                retryAfterSeconds);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
