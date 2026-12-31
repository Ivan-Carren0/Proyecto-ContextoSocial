package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityManagementExceptions.ActivityNotFoundException;
import cl.entrenos.activity.service.ActivityManagementExceptions.ParticipantRosterUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice(assignableTypes = {
        ActivityParticipantPrivacyController.class,
        ActivityParticipantRosterController.class
})
public class ActivityParticipantApiExceptionHandler {

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ActivityEnrollmentApiError> forbidden() {
        return error(HttpStatus.FORBIDDEN, "ACCOUNT_NOT_ELIGIBLE",
                "La cuenta no está habilitada para consultar esta información.");
    }

    @ExceptionHandler(ParticipantRosterUnavailableException.class)
    public ResponseEntity<ActivityEnrollmentApiError> rosterUnavailable() {
        return error(HttpStatus.FORBIDDEN, "PARTICIPANT_ROSTER_UNAVAILABLE",
                "La lista está disponible para quien organiza la actividad y sus participantes confirmados.");
    }

    @ExceptionHandler({ActivityNotFoundException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ActivityEnrollmentApiError> notFound() {
        return error(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "No se encontró la actividad solicitada.");
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ActivityEnrollmentApiError> invalidRequest() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "La solicitud no es válida.");
    }

    private static ResponseEntity<ActivityEnrollmentApiError> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ActivityEnrollmentApiError(code, message));
    }
}
