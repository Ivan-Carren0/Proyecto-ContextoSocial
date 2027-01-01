package cl.entrenos.messaging.web;

import cl.entrenos.messaging.service.ConversationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = ConversationController.class)
public class ConversationApiExceptionHandler {

    @ExceptionHandler(ConversationException.class)
    public ResponseEntity<ConversationApiError> conversationError(ConversationException exception) {
        String message = switch (exception.getCode()) {
            case "ACCOUNT_NOT_ELIGIBLE" -> "La cuenta personal no está habilitada para mensajería.";
            case "CONVERSATION_NOT_FOUND" -> "No se encontró la conversación solicitada.";
            case "CONVERSATION_NOT_SENDABLE" -> "No se puede iniciar o enviar mensajes en esta conversación.";
            case "MESSAGE_RATE_LIMITED" -> "Alcanzaste el límite de 15 mensajes por minuto. Podrás enviar otro mensaje en "
                    + exception.getRetryAfterSeconds() + " "
                    + (exception.getRetryAfterSeconds() == 1 ? "segundo." : "segundos.");
            default -> "La solicitud no es válida.";
        };
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl(CacheControl.noStore());
        if (exception.getRetryAfterSeconds() != null) {
            headers.set(HttpHeaders.RETRY_AFTER, Long.toString(exception.getRetryAfterSeconds()));
        }
        return new ResponseEntity<>(new ConversationApiError(exception.getCode(), message), headers,
                exception.getStatus());
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<ConversationApiError> invalidRequest() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .headers(headers -> headers.setCacheControl(CacheControl.noStore()))
                .body(new ConversationApiError("INVALID_REQUEST", "La solicitud no es válida."));
    }

    public record ConversationApiError(String code, String message) {
    }
}
