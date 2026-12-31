package cl.entrenos.account.web;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AccountAccessController {

    @GetMapping("/cuenta/acceso")
    public String accessConfirmation(Authentication authentication, Model model) {

        model.addAttribute(
                "canEditPersonProfile",
                authentication.getAuthorities()
                        .stream().anyMatch(authority ->
                                authority.getAuthority().equals("ROLE_PERSON")));

        model.addAttribute(
                "canManageOrganizationPosts",
                authentication.getAuthorities()
                        .stream().anyMatch(authority ->
                                authority.getAuthority().equals("ROLE_ORGANIZATION")));
        return "account/access-confirmation";
    }
}