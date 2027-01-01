package cl.entrenos.account.web;

import cl.entrenos.activity.service.ActivityCreationService;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AccountAccessController {

    private final ActivityCreationService activityCreationService;

    public AccountAccessController(
            ActivityCreationService activityCreationService
    ) {

        this.activityCreationService = activityCreationService;
    }

    @GetMapping("/cuenta/acceso")
    public String accessConfirmation(
            Authentication authentication,
            Model model
    ) {

        boolean canEditPersonProfile = authentication
                .getAuthorities()
                .stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_PERSON")
                );

        boolean canManageOrganizationPosts = authentication
                .getAuthorities()
                .stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_ORGANIZATION")
                );

        boolean canManageActivities =
                canManageOwnActivities(authentication);

        model.addAttribute(
                "canEditPersonProfile",
                canEditPersonProfile
        );

        model.addAttribute(
                "canManageOrganizationPosts",
                canManageOrganizationPosts
        );

        model.addAttribute(
                "canManageActivities",
                canManageActivities
        );

        return "account/access-confirmation";
    }

    private boolean canManageOwnActivities(
            Authentication authentication
    ) {

        if (authentication == null
                || !authentication.isAuthenticated()) {

            return false;
        }

        try {

            activityCreationService.getAuthorizedCreator(
                    authentication.getName()
            );

            return true;

        } catch (AccessDeniedException exception) {

            return false;
        }
    }
}