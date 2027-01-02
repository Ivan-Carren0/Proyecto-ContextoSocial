package cl.entrenos.emergency.web;

import cl.entrenos.emergency.service.EmergencyAlertService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/emergency-alerts")
public class EmergencyAlertController {
    private final EmergencyAlertService service;

    public EmergencyAlertController(EmergencyAlertService service) {
        this.service = service;
    }

    @ModelAttribute
    public void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @PostMapping
    public ResponseEntity<EmergencyAlertService.ActivationResult> activate(
            Authentication authentication,
            @RequestHeader("Idempotency-Key") String requestKey) {
        UUID key = parseIdempotencyKey(requestKey);
        EmergencyAlertService.ActivationResult result = service.activate(authentication.getName(), key);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result);
    }

    @GetMapping("/{id}")
    public EmergencyAlertService.EmergencyAlertStatusView status(
            Authentication authentication,
            @PathVariable UUID id) {
        return service.getStatus(authentication.getName(), id);
    }

    @PostMapping("/{id}/response")
    public EmergencyAlertService.EmergencyAlertStatusView respond(
            Authentication authentication,
            @PathVariable UUID id) {
        return service.respond(authentication.getName(), id);
    }

    @PostMapping("/{id}/cancel")
    public EmergencyAlertService.EmergencyAlertStatusView cancel(
            Authentication authentication,
            @PathVariable UUID id) {
        return service.cancel(authentication.getName(), id);
    }

    private UUID parseIdempotencyKey(String requestKey) {
        try {
            UUID key = UUID.fromString(requestKey);
            if (!key.toString().equalsIgnoreCase(requestKey)) throw new IllegalArgumentException();
            return key;
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key debe ser un UUID válido.");
        }
    }
}
