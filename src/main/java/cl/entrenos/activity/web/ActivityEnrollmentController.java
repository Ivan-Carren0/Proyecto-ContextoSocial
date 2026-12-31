package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityEnrollmentResponse;
import cl.entrenos.activity.service.ActivityEnrollmentService;
import cl.entrenos.activity.service.ActivityEnrollmentService.ReminderSummary;
import cl.entrenos.activity.service.ActivityEnrollmentService.RemindersViewedResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

import static cl.entrenos.activity.service.ActivityEnrollmentExceptions.InvalidActivityIdentifierException;

@RestController
@RequestMapping("/api")
public class ActivityEnrollmentController {

    private final ActivityEnrollmentService enrollmentService;

    public ActivityEnrollmentController(ActivityEnrollmentService enrollmentService) {
        this.enrollmentService = enrollmentService;
    }

    @GetMapping("/csrf")
    public CsrfTokenResponse csrfToken(CsrfToken csrfToken) {
        return new CsrfTokenResponse(csrfToken.getHeaderName(), csrfToken.getParameterName(), csrfToken.getToken());
    }

    @PostMapping("/actividades/{activityId}/inscripcion")
    public ResponseEntity<ActivityEnrollmentResponse> register(
            @PathVariable String activityId,
            Authentication authentication) {
        var result = enrollmentService.register(authentication.getName(), parseActivityId(activityId));
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.enrollment());
    }

    @GetMapping("/mi/inscripciones")
    public List<ActivityEnrollmentResponse> ownEnrollments(Authentication authentication) {
        return enrollmentService.getOwnEnrollments(authentication.getName());
    }

    @PostMapping("/mi/inscripciones/{activityId}/cancelacion")
    public ActivityEnrollmentResponse cancelParticipation(
            @PathVariable String activityId,
            Authentication authentication) {
        return enrollmentService.cancelParticipation(authentication.getName(), parseActivityId(activityId));
    }

    @GetMapping("/mi/inscripciones/recordatorios")
    public ReminderSummary unreadReminders(Authentication authentication) {
        return enrollmentService.getUnreadReminderSummary(authentication.getName());
    }

    @PostMapping("/mi/inscripciones/recordatorios/vistos")
    public RemindersViewedResult markRemindersViewed(Authentication authentication) {
        return enrollmentService.markCurrentRemindersViewed(authentication.getName());
    }

    private static UUID parseActivityId(String value) {
        try {
            UUID parsed = UUID.fromString(value);
            if (!parsed.toString().equalsIgnoreCase(value)) {
                throw new IllegalArgumentException("El identificador no es canónico.");
            }
            return parsed;
        } catch (IllegalArgumentException exception) {
            throw new InvalidActivityIdentifierException();
        }
    }

    public record CsrfTokenResponse(String headerName, String parameterName, String token) {
    }
}
