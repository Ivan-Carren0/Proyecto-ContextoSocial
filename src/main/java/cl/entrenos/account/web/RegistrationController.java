package cl.entrenos.account.web;

import cl.entrenos.account.service.EmailAlreadyRegisteredException;
import cl.entrenos.account.service.EmailVerificationService;
import cl.entrenos.account.service.InterestCatalog;
import cl.entrenos.account.service.InvalidRegistrationDataException;
import cl.entrenos.account.service.InvalidVerificationTokenException;
import cl.entrenos.account.service.PersonRegistrationService;
import cl.entrenos.account.service.RegistrationEmailDeliveryException;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import cl.entrenos.account.service.RegistrationPasswordPolicy;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Year;

@Controller
public class RegistrationController {

    private final PersonRegistrationService registrationService;
    private final EmailVerificationService verificationService;
    private final RegistrationOptionsProperties registrationOptions;

    public RegistrationController(PersonRegistrationService registrationService,
                                  EmailVerificationService verificationService,
                                  RegistrationOptionsProperties registrationOptions) {
        this.registrationService = registrationService;
        this.verificationService = verificationService;
        this.registrationOptions = registrationOptions;
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/registro";
    }

    @GetMapping("/registro")
    public String showRegistration(Model model) {
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", new RegistrationForm());
        }
        addRegistrationOptions(model);
        return "registration/form";
    }

    @PostMapping("/registro")
    public String register(@Valid @ModelAttribute("form") RegistrationForm form,
                           BindingResult bindingResult, Model model) {
        if (RegistrationPasswordPolicy.exceedsBcryptByteLimit(form.getPassword())) {
            bindingResult.rejectValue("password", "password.tooLong",
                    RegistrationPasswordPolicy.BYTE_LENGTH_ERROR);
        }
        if (bindingResult.hasErrors()) {
            form.setPassword("");
            addRegistrationOptions(model);
            return "registration/form";
        }

        try {
            registrationService.register(form);
            return "redirect:/registro/pendiente";
        } catch (EmailAlreadyRegisteredException exception) {
            bindingResult.rejectValue("email", "email.duplicate", exception.getMessage());
        } catch (InvalidRegistrationDataException exception) {
            bindingResult.rejectValue(exception.getField(), "registration.invalid", exception.getMessage());
        } catch (RegistrationEmailDeliveryException ignored) {
            model.addAttribute("emailDeliveryUnconfirmed", true);
            return "registration/pending";
        }
        form.setPassword("");
        addRegistrationOptions(model);
        return "registration/form";
    }

    @GetMapping("/registro/pendiente")
    public String pendingRegistration() {
        return "registration/pending";
    }

    @GetMapping("/registro/verificar")
    public String prepareEmailVerification(@RequestParam(required = false) String token,
                                           Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("token", token);
        model.addAttribute("usable", verificationService.isUsable(token));
        return "registration/verify-email";
    }

    @PostMapping("/registro/verificar")
    public String verifyEmail(@RequestParam(required = false) String token,
                              Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        try {
            verificationService.verify(token);
            model.addAttribute("verified", true);
        } catch (InvalidVerificationTokenException exception) {
            model.addAttribute("verified", false);
        }
        return "registration/verification-result";
    }

    @PostMapping("/registro/reenvio")
    public String resendVerification(@RequestParam(required = false) String email, Model model) {
        try {
            verificationService.requestResend(email);
        } catch (RegistrationEmailDeliveryException ignored) {
            // Keep the response generic and avoid exposing account existence or SMTP status.
        }
        model.addAttribute("resendRequested", true);
        return "registration/pending";
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    private void addRegistrationOptions(Model model) {
        model.addAttribute("interestOptions", InterestCatalog.options());
        model.addAttribute("personalGoalOptions", registrationOptions.getPersonalGoalOptions());
        model.addAttribute("communeOptions", registrationOptions.getCommuneOptions());
        model.addAttribute("currentYear", Year.now().getValue());
    }
}
