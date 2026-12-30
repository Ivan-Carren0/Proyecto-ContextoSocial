package cl.entrenos.account.web;

import cl.entrenos.account.service.OrganizationVerificationService;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
@RequestMapping("/admin/organizaciones")
public class AdminOrganizationReviewController {

    private final OrganizationVerificationService verificationService;

    public AdminOrganizationReviewController(OrganizationVerificationService verificationService) {
        this.verificationService = verificationService;
    }

    @GetMapping("/revision")
    public String reviewQueue(@AuthenticationPrincipal UserDetails administrator, Model model) {

        String adminEmail = administrator.getUsername();
        model.addAttribute(
                "pendingOrganizations",
                verificationService.findOrganizationsByState(adminEmail, OrganizationVerificationState.PENDING)
        );

        model.addAttribute(
                "verifiedOrganizations",
                verificationService.findOrganizationsByState(adminEmail, OrganizationVerificationState.VERIFIED)
        );

        model.addAttribute(
                "rejectedOrganizations",
                verificationService.findOrganizationsByState(adminEmail, OrganizationVerificationState.REJECTED)
        );

        model.addAttribute(
                "revokedOrganizations",
                verificationService.findOrganizationsByState(adminEmail, OrganizationVerificationState.REVOKED)
        );

        model.addAttribute("decisionForm", new ReviewDecisionForm());
        return "admin/organization-review-queue";
    }

    @PostMapping("/{accountId}/decision")
    public String decide(
            @PathVariable UUID accountId,
            @Valid @ModelAttribute("decisionForm") ReviewDecisionForm form,
            BindingResult bindingResult,
            @AuthenticationPrincipal UserDetails administrator,
            RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {

            redirectAttributes.addFlashAttribute(
                    "reviewError",
                    "Selecciona una decisión e ingresa un motivo válido."
            );

            return "redirect:/admin/organizaciones/revision";
        }

        try {

            verificationService.reviewOrganization(accountId, administrator.getUsername(), form.getDecision(), form.getReason());

            redirectAttributes.addFlashAttribute("reviewSuccess", "La decisión quedó registrada correctamente.");

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirectAttributes.addFlashAttribute("reviewError", exception.getMessage());
        }

        return "redirect:/admin/organizaciones/revision";
    }

    @PostMapping("/{accountId}/revocar")
    public String revoke(
            @PathVariable UUID accountId,
            @RequestParam(name = "reason", required = false) String reason,
            @AuthenticationPrincipal UserDetails administrator,
            RedirectAttributes redirectAttributes) {

        try {

            int cancelledActivities =
                    verificationService.revokeOrganization(accountId, administrator.getUsername(), reason);

            redirectAttributes.addFlashAttribute("reviewSuccess",
                    "Verificación revocada. Actividades canceladas: " + cancelledActivities);

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirectAttributes.addFlashAttribute("reviewError", exception.getMessage());
        }
        return "redirect:/admin/organizaciones/revision";
    }
}