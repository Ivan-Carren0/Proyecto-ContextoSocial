package cl.entrenos.activity.web;

import cl.entrenos.activity.service.InvalidActivityDataException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import static cl.entrenos.activity.service.ActivityManagementExceptions.ActivityNotEditableException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.ActivityNotFoundException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.CancellationClosedException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.CapacityBelowConfirmedException;
import static cl.entrenos.activity.service.ActivityManagementExceptions.ParticipantRosterUnavailableException;

@RestControllerAdvice(assignableTypes = ActivityManagementController.class)
public class ActivityManagementApiExceptionHandler {
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ActivityEnrollmentApiError> forbidden() {
        return error(HttpStatus.FORBIDDEN, "ACCOUNT_NOT_ELIGIBLE", "La cuenta no está habilitada para administrar actividades.");
    }

    @ExceptionHandler({ActivityNotFoundException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ActivityEnrollmentApiError> notFound() {
        return error(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "No se encontró la actividad solicitada.");
    }

    @ExceptionHandler(ActivityNotEditableException.class)
    public ResponseEntity<ActivityEnrollmentApiError> notEditable() {
        return error(HttpStatus.CONFLICT, "ACTIVITY_NOT_EDITABLE", "La actividad ya no se puede modificar.");
    }

    @ExceptionHandler(CancellationClosedException.class)
    public ResponseEntity<ActivityEnrollmentApiError> cancellationClosed() {
        return error(HttpStatus.CONFLICT, "CANCELLATION_CLOSED", "El plazo para cancelar la actividad terminó.");
    }

    @ExceptionHandler(CapacityBelowConfirmedException.class)
    public ResponseEntity<ActivityEnrollmentApiError> capacityTooLow() {
        return error(HttpStatus.CONFLICT, "CAPACITY_BELOW_CONFIRMED", "Los cupos no pueden ser menores que las inscripciones confirmadas.");
    }

    @ExceptionHandler(ParticipantRosterUnavailableException.class)
    public ResponseEntity<ActivityEnrollmentApiError> rosterUnavailable() {
        return error(HttpStatus.FORBIDDEN, "PARTICIPANT_ROSTER_UNAVAILABLE", "La lista de participantes está disponible para organizaciones.");
    }

    @ExceptionHandler(InvalidActivityDataException.class)
    public ResponseEntity<ActivityEnrollmentApiError> invalidActivity(InvalidActivityDataException exception) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_DATA", exception.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ActivityEnrollmentApiError> unreadableRequest() {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "La solicitud no es válida.");
    }

    private static ResponseEntity<ActivityEnrollmentApiError> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ActivityEnrollmentApiError(code, message));
    }
}
