package cl.entrenos.emergency.web;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = EmergencyAlertController.class)
public class EmergencyAlertApiExceptionHandler {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> serviceError(ResponseStatusException exception) {
        HttpStatus status = HttpStatus.resolve(exception.getStatusCode().value());
        if (status == null) status = HttpStatus.INTERNAL_SERVER_ERROR;
        String code = switch (status) {
            case BAD_REQUEST -> "INVALID_REQUEST";
            case UNAUTHORIZED -> "AUTHENTICATION_REQUIRED";
            case FORBIDDEN -> "PERMISSION_DENIED";
            case NOT_FOUND -> "EMERGENCY_ALERT_NOT_FOUND";
            case CONFLICT -> "STATE_CONFLICT";
            case TOO_MANY_REQUESTS -> "RATE_LIMITED";
            default -> "INTERNAL_ERROR";
        };
        String message = switch (status) {
            case BAD_REQUEST -> "La solicitud no es válida.";
            case UNAUTHORIZED -> "Se requiere una sesión autenticada.";
            case FORBIDDEN -> "La solicitud fue rechazada por autorización o CSRF.";
            case NOT_FOUND -> "La alerta no está disponible.";
            case CONFLICT -> "La alerta no está disponible para esta transición.";
            case TOO_MANY_REQUESTS -> "Espera antes de volver a intentar.";
            default -> "No se pudo completar la solicitud.";
        };
        return response(status, new ApiError(code, message));
    }

    @ExceptionHandler({MissingRequestHeaderException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiError> invalidRequest() {
        return response(HttpStatus.BAD_REQUEST, new ApiError("INVALID_REQUEST", "La solicitud no es válida."));
    }

    private ResponseEntity<ApiError> response(HttpStatus status, ApiError error) {
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl(CacheControl.noStore());
        headers.set("Referrer-Policy", "no-referrer");
        return new ResponseEntity<>(error, headers, status);
    }

    public record ApiError(String code, String message) { }
}
