package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.AccountNotEligibleException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityCancelledException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityFullException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.ActivityNotPublishedException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.CancellationClosedException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.EnrollmentNotFoundException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.InvalidActivityIdentifierException;
import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.RegistrationClosedException;

@RestControllerAdvice(assignableTypes = ActivityEnrollmentController.class)
public class ActivityEnrollmentApiExceptionHandler {

    @ExceptionHandler(AccountNotEligibleException.class)
    public ResponseEntity<ActivityEnrollmentApiError> accountNotEligible() {
        return error(HttpStatus.FORBIDDEN, "ACCOUNT_NOT_ELIGIBLE",
                "La cuenta no está habilitada para administrar inscripciones.");
    }

    @ExceptionHandler({ActivityNotFoundException.class, InvalidActivityIdentifierException.class})
    public ResponseEntity<ActivityEnrollmentApiError> activityNotFound() {
        return error(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "No se encontró la actividad solicitada.");
    }

    @ExceptionHandler(EnrollmentNotFoundException.class)
    public ResponseEntity<ActivityEnrollmentApiError> enrollmentNotFound() {
        return error(HttpStatus.NOT_FOUND, "ENROLLMENT_NOT_FOUND",
                "No se encontró una inscripción propia para esta actividad.");
    }

    @ExceptionHandler(ActivityCancelledException.class)
    public ResponseEntity<ActivityEnrollmentApiError> activityCancelled() {
        return error(HttpStatus.CONFLICT, "ACTIVITY_CANCELLED",
                "La actividad fue cancelada y la inscripción no puede modificarse.");
    }

    @ExceptionHandler(ActivityNotPublishedException.class)
    public ResponseEntity<ActivityEnrollmentApiError> activityNotPublished() {
        return error(HttpStatus.CONFLICT, "ACTIVITY_NOT_PUBLISHED", "La actividad no está publicada.");
    }

    @ExceptionHandler(ActivityFullException.class)
    public ResponseEntity<ActivityEnrollmentApiError> activityFull() {
        return error(HttpStatus.CONFLICT, "ACTIVITY_FULL", "La actividad no tiene cupos disponibles.");
    }

    @ExceptionHandler(RegistrationClosedException.class)
    public ResponseEntity<ActivityEnrollmentApiError> registrationClosed() {
        return error(HttpStatus.CONFLICT, "REGISTRATION_CLOSED", "El plazo de inscripción terminó.");
    }

    @ExceptionHandler(CancellationClosedException.class)
    public ResponseEntity<ActivityEnrollmentApiError> cancellationClosed() {
        return error(HttpStatus.CONFLICT, "CANCELLATION_CLOSED", "El plazo para cancelar terminó.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ActivityEnrollmentApiError> invalidRequest() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "La solicitud no es válida.");
    }

    private static ResponseEntity<ActivityEnrollmentApiError> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ActivityEnrollmentApiError(code, message));
    }
}
