package cl.entrenos.activity.web;

import cl.entrenos.activity.service.SavedActivityService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
public class SavedActivityController {

    private final SavedActivityService savedActivityService;

    public SavedActivityController(SavedActivityService savedActivityService) {
        this.savedActivityService = savedActivityService;
    }

    @GetMapping("/actividades/guardadas")
    public String showOwnSavedActivities(Authentication authentication, Model model) {
        model.addAttribute("savedActivities",
                savedActivityService.getOwnSavedActivities(authentication.getName()));
        return "activity/saved";
    }

    @PostMapping("/actividades/{activityId}/guardar")
    public String saveActivity(@PathVariable UUID activityId, Authentication authentication,
                               RedirectAttributes redirectAttributes) {
        savedActivityService.saveActivity(authentication.getName(), activityId);
        redirectAttributes.addFlashAttribute("notice", "La actividad quedó guardada para verla después.");
        return "redirect:/actividades/guardadas";
    }

    @PostMapping("/actividades/{activityId}/quitar-guardado")
    public String removeSavedActivity(@PathVariable UUID activityId, Authentication authentication,
                                      RedirectAttributes redirectAttributes) {
        savedActivityService.removeSavedActivity(authentication.getName(), activityId);
        redirectAttributes.addFlashAttribute("notice", "La actividad se quitó de tus guardados.");
        return "redirect:/actividades/guardadas";
    }
}
