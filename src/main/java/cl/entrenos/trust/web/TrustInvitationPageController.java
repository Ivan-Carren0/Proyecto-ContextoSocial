package cl.entrenos.trust.web;

import cl.entrenos.account.service.PersonProfileService;
import cl.entrenos.trust.service.TrustService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.UUID;

@Controller
@RequestMapping("/trust/invitations")
public class TrustInvitationPageController {

    private final TrustService trustService;
    private final PersonProfileService profileService;

    public TrustInvitationPageController(
            TrustService trustService,
            PersonProfileService profileService) {

        this.trustService = trustService;
        this.profileService = profileService;
    }

    @ModelAttribute
    public void preparePage(
            Authentication authentication,
            HttpServletResponse response,
            Model model) {

        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");

        model.addAttribute(
                "textSizeClass",
                "text-size-" + profileService
                        .textSizeForViewer(authentication.getName())
                        .name()
                        .toLowerCase(Locale.ROOT));
    }

    @GetMapping("/{token}")
    public String showInvitation(
            Authentication authentication,
            @PathVariable String token,
            Model model) {

        model.addAttribute(
                "invitation",
                trustService.getReceivedInvitation(
                        authentication.getName(), token));

        model.addAttribute("token", token);

        return "trust/invitation";
    }

    @PostMapping("/{id}/decision")
    public String respond(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestParam String token,
            @RequestParam TrustService.InvitationDecision decision,
            Model model) {

        model.addAttribute(
                "decisionResult",
                trustService.respond(
                        authentication.getName(),
                        id,
                        token,
                        decision));

        return "trust/invitation";
    }
}