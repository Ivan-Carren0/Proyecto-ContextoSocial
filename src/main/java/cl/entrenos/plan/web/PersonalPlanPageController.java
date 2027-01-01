package cl.entrenos.plan.web;

import cl.entrenos.account.service.NotificationPreferenceService;
import cl.entrenos.account.service.PersonProfileService;
import cl.entrenos.plan.service.PersonalPlanService;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Locale;

@Controller
@RequestMapping("/mi-plan")
public class PersonalPlanPageController {

    private final PersonalPlanService planService;

    private final NotificationPreferenceService
            preferenceService;

    private final PersonProfileService profileService;

    public PersonalPlanPageController(
            PersonalPlanService planService,
            NotificationPreferenceService preferenceService,
            PersonProfileService profileService
    ) {

        this.planService = planService;
        this.preferenceService = preferenceService;
        this.profileService = profileService;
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

    @GetMapping
    public String showPlan(
            Authentication authentication,
            Model model
    ) {

        PersonalPlanService.PersonalPlanView plan =
                planService.getPersonalPlan(
                        authentication.getName()
                );

        String textSizeClass = "text-size-"
                + profileService
                .textSizeForViewer(
                        authentication.getName()
                )
                .name()
                .toLowerCase(Locale.ROOT);

        model.addAttribute(
                "textSizeClass",
                textSizeClass
        );

        model.addAttribute("plan", plan);

        return "plan/plan";
    }

    @PostMapping("/recordatorios")
    public String updateReminder(
            Authentication authentication,
            @RequestParam("enabled") boolean enabled,
            RedirectAttributes redirectAttributes
    ) {

        preferenceService.updateEventReminder(
                authentication.getName(),
                enabled
        );

        redirectAttributes.addFlashAttribute(
                "notice",
                enabled
                        ? "Recordatorios activados correctamente."
                        : "Recordatorios desactivados correctamente."
        );

        return "redirect:/mi-plan";
    }
}