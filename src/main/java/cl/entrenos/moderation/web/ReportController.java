package cl.entrenos.moderation.web;

import cl.entrenos.moderation.domain.ModerationReason;
import cl.entrenos.moderation.domain.ModerationTargetType;
import cl.entrenos.moderation.service.ModerationService;
import cl.entrenos.moderation.validation.CodePointLength;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ModerationService moderationService;

    public ReportController(ModerationService moderationService) { this.moderationService = moderationService; }

    @ModelAttribute
    public void privateResponse(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ModerationService.ReportConfirmation create(Authentication authentication,
                                                        @Valid @RequestBody CreateReportRequest request) {
        return moderationService.createReport(authentication.getName(),
                new ModerationService.CreateReportCommand(request.targetType(), request.targetAccountId(),
                        request.targetActivityId(), request.reason(), request.otherDescription()));
    }

    public record CreateReportRequest(@NotNull ModerationTargetType targetType,
                                      UUID targetAccountId,
                                      UUID targetActivityId,
                                      @NotNull ModerationReason reason,
                                      @CodePointLength(max = 2000)
                                      String otherDescription) {
        @AssertTrue(message = "La descripción no coincide con el motivo seleccionado.")
        public boolean isDescriptionConsistent() {
            if (reason == null) return true;
            if (reason == ModerationReason.OTROS) {
                return otherDescription != null && !otherDescription.strip().isEmpty();
            }
            return otherDescription == null || otherDescription.isBlank();
        }
    }
}
