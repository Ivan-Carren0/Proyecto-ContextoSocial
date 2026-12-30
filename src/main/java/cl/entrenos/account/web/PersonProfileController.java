package cl.entrenos.account.web;

import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.service.InterestCatalog;
import cl.entrenos.account.service.InvalidPersonProfileException;
import cl.entrenos.account.service.PersonProfileService;
import cl.entrenos.account.service.PersonProfileView;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Year;
import java.util.Locale;
import java.util.UUID;

@Controller
public class PersonProfileController {

    private final PersonProfileService profileService;
    private final RegistrationOptionsProperties registrationOptions;

    public PersonProfileController(PersonProfileService profileService,
                                   RegistrationOptionsProperties registrationOptions) {
        this.profileService = profileService;
        this.registrationOptions = registrationOptions;
    }

    @GetMapping("/perfil")
    public String showOwnProfile(Authentication authentication, Model model) {
        addOwnProfileModel(authentication, model);
        return "account/profile";
    }

    @PostMapping("/perfil")
    public String updateOwnProfile(@Valid @ModelAttribute("form") PersonProfileForm form,
                                   BindingResult bindingResult, Authentication authentication,
                                   Model model, RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            addOwnProfileModel(authentication, model);
            return "account/profile";
        }
        try {
            profileService.updateOwnProfile(authentication.getName(), form.toCommand());
            redirectAttributes.addFlashAttribute("profileSaved", true);
            return "redirect:/perfil";
        } catch (InvalidPersonProfileException exception) {
            bindingResult.rejectValue(exception.getField(), "profile.invalid", exception.getMessage());
            addOwnProfileModel(authentication, model);
            return "account/profile";
        }
    }

    @GetMapping("/personas/{accountId}/perfil")
    public String showPublicProfile(@PathVariable UUID accountId, Model model) {
        model.addAttribute("publicProfile", profileService.getPublicProfile(accountId));
        return "account/public-profile";
    }

    private void addOwnProfileModel(Authentication authentication, Model model) {
        PersonProfileView profile = profileService.getOwnProfile(authentication.getName());
        model.addAttribute("profile", profile);
        PersonProfileForm form;
        if (!model.containsAttribute("form")) {
            form = PersonProfileForm.from(profile);
            model.addAttribute("form", form);
        } else {
            form = (PersonProfileForm) model.asMap().get("form");
        }
        model.addAttribute("interestOptions", InterestCatalog.options());
        model.addAttribute("personalGoalOptions", registrationOptions.getPersonalGoalOptions());
        model.addAttribute("communeOptions", registrationOptions.getCommuneOptions());
        model.addAttribute("textSizeOptions", TextSize.values());
        model.addAttribute("currentYear", Year.now().getValue());
        TextSize textSize = form.getTextSize() == null ? profile.textSize() : form.getTextSize();
        model.addAttribute("textSizeClass", "text-size-" + textSize.name().toLowerCase(Locale.ROOT));
    }
}
