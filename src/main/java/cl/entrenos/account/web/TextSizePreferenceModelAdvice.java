package cl.entrenos.account.web;

import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.service.PersonProfileService;
import cl.entrenos.activity.web.ActivityCreationController;
import cl.entrenos.activity.web.ActivityDetailController;
import cl.entrenos.activity.web.ActivitySearchController;
import cl.entrenos.activity.web.OrganizationPostController;
import cl.entrenos.activity.web.SavedActivityController;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.Locale;

@ControllerAdvice(assignableTypes = {AccountAccessController.class, AdminReviewController.class,
        PersonProfileController.class, ActivityCreationController.class, ActivityDetailController.class,
        ActivitySearchController.class, OrganizationPostController.class, SavedActivityController.class})
public class TextSizePreferenceModelAdvice {

    private final PersonProfileService profileService;

    public TextSizePreferenceModelAdvice(PersonProfileService profileService) {
        this.profileService = profileService;
    }

    @ModelAttribute("textSizeClass")
    public String textSizeClass(Authentication authentication) {
        TextSize textSize = TextSize.STANDARD;
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_PERSON"))) {
            textSize = profileService.textSizeForViewer(authentication.getName());
        }
        return "text-size-" + textSize.name().toLowerCase(Locale.ROOT);
    }
}
