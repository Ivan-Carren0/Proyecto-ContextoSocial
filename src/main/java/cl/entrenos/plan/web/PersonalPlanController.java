package cl.entrenos.plan.web;

import cl.entrenos.account.service.NotificationPreferenceService;
import cl.entrenos.plan.service.PersonalPlanService;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
public class PersonalPlanController {

    private final PersonalPlanService planService;

    private final NotificationPreferenceService
            preferenceService;

    public PersonalPlanController(
            PersonalPlanService planService,
            NotificationPreferenceService preferenceService
    ) {

        this.planService = planService;
        this.preferenceService = preferenceService;
    }

    @ModelAttribute
    public void preventCaching(
            HttpServletResponse response
    ) {

        response.setHeader(
                "Cache-Control",
                "no-store, private"
        );

        response.setHeader(
                "Pragma",
                "no-cache"
        );
    }

    @GetMapping("/plan")
    public PersonalPlanService.PersonalPlanView getPlan(
            Authentication authentication
    ) {

        return planService.getPersonalPlan(
                authentication.getName()
        );
    }

    @GetMapping("/notifications/preferences")
    public NotificationPreferenceService.NotificationPreferenceView
    getPreferences(Authentication authentication) {

        return preferenceService.getPreferences(
                authentication.getName()
        );
    }

    @PatchMapping("/notifications/preferences")
    public NotificationPreferenceService.NotificationPreferenceView
    updatePreferences(
            Authentication authentication,
            @Valid @RequestBody
            UpdateReminderPreferenceRequest request
    ) {

        return preferenceService.updateEventReminder(
                authentication.getName(),
                request.eventReminderEnabled()
        );
    }

    public record UpdateReminderPreferenceRequest(

            @NotNull(
                    message = "Indica si deseas activar los recordatorios."
            )
            Boolean eventReminderEnabled

    ) {
    }
}