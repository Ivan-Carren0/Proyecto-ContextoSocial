package cl.entrenos.activity.web;

import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.service.ActivityCreationService;
import cl.entrenos.activity.service.InvalidActivityDataException;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ActivityCreationController {

    private final ActivityCreationService activityCreationService;

    public ActivityCreationController(ActivityCreationService activityCreationService) {
        this.activityCreationService = activityCreationService;
    }

    @GetMapping("/actividades/crear")
    public String showCreateForm(Authentication authentication, Model model) {
        activityCreationService.requireAuthorizedCreator(authentication.getName());
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", new ActivityCreationForm());
        }
        model.addAttribute("categoryOptions", activityCreationService.getCategoryOptions());
        model.addAttribute("communeOptions", activityCreationService.getCommuneOptions());
        return "activity/create";
    }

    @PostMapping("/actividades")
    public String createActivity(@Valid @ModelAttribute("form") ActivityCreationForm form,
                                 BindingResult bindingResult, Authentication authentication,
                                 Model model, RedirectAttributes redirectAttributes) {
        activityCreationService.requireAuthorizedCreator(authentication.getName());
        if (bindingResult.hasErrors()) {
            model.addAttribute("categoryOptions", activityCreationService.getCategoryOptions());
            model.addAttribute("communeOptions", activityCreationService.getCommuneOptions());
            return "activity/create";
        }
        try {
            Activity activity = activityCreationService.create(authentication.getName(), form.toCommand());
            redirectAttributes.addFlashAttribute("createdTitle", activity.getTitle());
            return "redirect:/actividades/crear";
        } catch (InvalidActivityDataException exception) {
            bindingResult.rejectValue(exception.getField(), "activity.invalid", exception.getMessage());
            model.addAttribute("categoryOptions", activityCreationService.getCategoryOptions());
            model.addAttribute("communeOptions", activityCreationService.getCommuneOptions());
            return "activity/create";
        }
    }
}
