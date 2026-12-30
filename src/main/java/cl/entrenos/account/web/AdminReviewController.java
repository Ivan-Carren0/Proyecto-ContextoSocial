package cl.entrenos.account.web;

import cl.entrenos.account.service.AdminReviewService;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
public class AdminReviewController {

    private final AdminReviewService reviewService;

    public AdminReviewController(AdminReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/admin/personas/revision")
    public String reviewQueue(Model model) {
        model.addAttribute("pendingPeople", reviewService.findPendingPeopleForReview());
        model.addAttribute("decisionForm", new ReviewDecisionForm());
        return "admin/person-review-queue";
    }

    @PostMapping("/admin/personas/{accountId}/decision")
    public String decide(@PathVariable UUID accountId,
                         @Valid @ModelAttribute("decisionForm") ReviewDecisionForm form,
                         BindingResult bindingResult,
                         @AuthenticationPrincipal UserDetails administrator,
                         RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("reviewError", "Selecciona una decisión y escribe el motivo.");
            return "redirect:/admin/personas/revision";
        }
        try {
            reviewService.reviewPerson(accountId, administrator.getUsername(), form.getDecision(), form.getReason());
            redirectAttributes.addFlashAttribute("reviewSuccess", "La decisión quedó registrada.");
        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirectAttributes.addFlashAttribute("reviewError", exception.getMessage());
        }
        return "redirect:/admin/personas/revision";
    }
}
