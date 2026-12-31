package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivitySupportNeedsService;
import cl.entrenos.activity.service.ActivitySupportNeedsService.ConsentStatus;
import cl.entrenos.activity.service.ActivitySupportNeedsService.ConsentView;
import cl.entrenos.activity.service.ActivitySupportNeedsService.ParticipantSupportNeeds;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Controller
public class ActivitySupportNeedsController {

    private final ActivitySupportNeedsService supportNeedsService;

    public ActivitySupportNeedsController(
            ActivitySupportNeedsService supportNeedsService) {

        this.supportNeedsService = supportNeedsService;
    }

    @ModelAttribute
    public void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/actividades/{activityId}/necesidades-apoyo")
    public String showSupportNeeds(
            @PathVariable UUID activityId,
            Authentication authentication,
            Model model) {

        model.addAttribute(
                "supportPage",
                supportNeedsService.getPage(
                        authentication.getName(), activityId));

        return "activity/support-needs";
    }

    @PostMapping("/actividades/{activityId}/necesidades-apoyo")
    public String updateConsent(
            @PathVariable UUID activityId,
            @RequestParam boolean shareSupportNeeds,
            Authentication authentication) {

        supportNeedsService.changeConsent(
                authentication.getName(),
                activityId,
                shareSupportNeeds);

        return "redirect:/actividades/"
                + activityId + "/necesidades-apoyo";
    }

    @ResponseBody
    @GetMapping("/api/mi/inscripciones/{activityId}/necesidades-apoyo")
    public ConsentView getOwnConsent(
            @PathVariable UUID activityId,
            Authentication authentication) {

        return supportNeedsService.getOwnConsent(
                authentication.getName(), activityId);
    }

    @ResponseBody
    @PostMapping("/api/mi/inscripciones/{activityId}/necesidades-apoyo")
    public ConsentStatus updateConsentApi(
            @PathVariable UUID activityId,
            @RequestBody ConsentRequest request,
            Authentication authentication) {

        if (request == null || request.shareSupportNeeds() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Debes indicar el consentimiento.");
        }

        return supportNeedsService.changeConsent(
                authentication.getName(),
                activityId,
                request.shareSupportNeeds());
    }

    @ResponseBody
    @GetMapping("/api/actividades/{activityId}/necesidades-apoyo")
    public List<ParticipantSupportNeeds> getOrganizerSupportNeeds(
            @PathVariable UUID activityId,
            Authentication authentication) {

        return supportNeedsService.getOrganizerSupportNeeds(
                authentication.getName(), activityId);
    }

    public record ConsentRequest(Boolean shareSupportNeeds) {
    }
}