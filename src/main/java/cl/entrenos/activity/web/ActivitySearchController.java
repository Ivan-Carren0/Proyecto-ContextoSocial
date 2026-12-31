package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivitySearchResult;
import cl.entrenos.activity.service.ActivitySearchService;
import cl.entrenos.activity.service.InvalidActivitySearchException;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;

@Controller
public class ActivitySearchController {

    private final ActivitySearchService activitySearchService;

    public ActivitySearchController(ActivitySearchService activitySearchService) {
        this.activitySearchService = activitySearchService;
    }

    @GetMapping("/actividades")
    public String search(@Valid @ModelAttribute("filters") ActivitySearchForm form,
                         BindingResult bindingResult,
                         Authentication authentication,
                         Model model,
                         @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page) {
        model.addAttribute("categoryOptions", activitySearchService.categoryOptions());
        model.addAttribute("communeOptions", activitySearchService.communeOptions());
        model.addAttribute("dateOptions", cl.entrenos.activity.service.ActivityDateFilter.values());
        model.addAttribute("authenticated", isAuthenticated(authentication));

        if (bindingResult.hasErrors()) {
            model.addAttribute("results", Page.empty(PageRequest.of(0, ActivitySearchService.PAGE_SIZE)));
            return "activity/search";
        }

        try {
            ActivitySearchResult results = activitySearchService.search(form.toCriteria(), viewerEmail(authentication), page);
            model.addAttribute("results", results.activities());
            model.addAttribute("proximityUnavailable", results.proximityUnavailable());
        } catch (InvalidActivitySearchException exception) {
            bindingResult.rejectValue(exception.getField(), "activitySearch.invalid", exception.getMessage());
            model.addAttribute("results", Page.empty(PageRequest.of(0, ActivitySearchService.PAGE_SIZE)));
        }
        return "activity/search";
    }

    private static String viewerEmail(Authentication authentication) {
        return isAuthenticated(authentication) ? authentication.getName() : null;
    }

    private static boolean isAuthenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }
}
