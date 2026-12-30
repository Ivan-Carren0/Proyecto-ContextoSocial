package cl.entrenos.account.web;

import cl.entrenos.account.service.EmailAlreadyRegisteredException;
import cl.entrenos.account.service.InvalidRegistrationDataException;
import cl.entrenos.account.service.OrganizationRegistrationOptionsProperties;
import cl.entrenos.account.service.OrganizationRegistrationService;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/registro/organizacion")
public class OrganizationRegistrationController {

    private final OrganizationRegistrationService registrationService;
    private final OrganizationRegistrationOptionsProperties registrationOptions;

    public OrganizationRegistrationController(
            OrganizationRegistrationService registrationService,
            OrganizationRegistrationOptionsProperties registrationOptions) {
        this.registrationService = registrationService;
        this.registrationOptions = registrationOptions;
    }

    @GetMapping
    public String showRegistration(Model model) {
        model.addAttribute("form", new OrganizationRegistrationForm());
        addRegistrationOptions(model);
        return "registration/organization-form";
    }

    @PostMapping
    public String register(
            @Valid @ModelAttribute("form") OrganizationRegistrationForm form,
            BindingResult bindingResult,
            Model model) {

        if (!bindingResult.hasErrors()) {
            try {
                registrationService.register(form);
                return "redirect:/registro/organizacion/pendiente";
            } catch (EmailAlreadyRegisteredException exception) {

                bindingResult.rejectValue("email", "email.duplicate", exception.getMessage());

            } catch (InvalidRegistrationDataException exception) {
                bindingResult.rejectValue(exception.getField(), "registration.invalid", exception.getMessage());
            }
        }
        form.setPassword("");
        addRegistrationOptions(model);
        return "registration/organization-form";
    }

    @GetMapping("/pendiente")
    public String pendingRegistration() {
        return "registration/organization-pending";
    }

    private void addRegistrationOptions(Model model) {
        model.addAttribute("organizationTypes", registrationOptions.getOrganizationTypes());
    }
}