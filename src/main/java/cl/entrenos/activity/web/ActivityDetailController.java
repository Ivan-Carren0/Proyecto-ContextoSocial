package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivitySearchService;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Controller
public class ActivityDetailController {

    private final ActivitySearchService activitySearchService;

    public ActivityDetailController(ActivitySearchService activitySearchService) {
        this.activitySearchService = activitySearchService;
    }

    @GetMapping("/actividades/{activityId}")
    public String showActivity(@PathVariable String activityId, Authentication authentication, Model model) {
        UUID parsedActivityId = parseActivityId(activityId);
        return activitySearchService.findPublishedActivity(parsedActivityId, viewerEmail(authentication))
                .map(activity -> {
                    model.addAttribute("activity", activity);
                    model.addAttribute("authenticated", isAuthenticated(authentication));
                    return "activity/detail";
                })
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static UUID parseActivityId(String value) {
        try {
            UUID parsed = UUID.fromString(value);
            if (!parsed.toString().equalsIgnoreCase(value)) {
                throw new IllegalArgumentException("Non-canonical UUID");
            }
            return parsed;
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static String viewerEmail(Authentication authentication) {
        return isAuthenticated(authentication) ? authentication.getName() : null;
    }

    private static boolean isAuthenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }
}
