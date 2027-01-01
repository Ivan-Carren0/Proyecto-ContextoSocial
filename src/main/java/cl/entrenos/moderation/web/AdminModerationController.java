package cl.entrenos.moderation.web;

import cl.entrenos.moderation.domain.ModerationDecision;
import cl.entrenos.moderation.service.ModerationService;
import cl.entrenos.moderation.validation.CodePointLength;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
public class AdminModerationController {

    private final ModerationService moderationService;

    public AdminModerationController(ModerationService moderationService) { this.moderationService = moderationService; }

    @ModelAttribute
    public void privateResponse(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @GetMapping("/reportes")
    public List<ModerationService.ReportView> pending(Authentication authentication) {
        return moderationService.pendingReports(authentication.getName());
    }

    @PostMapping("/reportes/{reportId}/decision")
    public ModerationService.ReportView decide(Authentication authentication,
                                                @PathVariable UUID reportId,
                                                @Valid @RequestBody DecisionRequest request) {
        return moderationService.decide(authentication.getName(), reportId,
                request.decision(), request.reason());
    }

    @PostMapping("/cuentas/{accountId}/sancion/levantamiento")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void liftPersonSanction(Authentication authentication, @PathVariable UUID accountId,
                                   @Valid @RequestBody LiftSanctionRequest request) {
        moderationService.liftPersonSanction(authentication.getName(), accountId, request.reason());
    }

    public record DecisionRequest(@NotNull ModerationDecision decision,
                                  @NotBlank @CodePointLength(max = 500) String reason) { }
    public record LiftSanctionRequest(@NotBlank @CodePointLength(max = 500) String reason) { }
}
