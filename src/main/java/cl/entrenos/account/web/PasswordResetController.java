package cl.entrenos.account.web;

import cl.entrenos.account.service.InvalidPasswordResetTokenException;
import cl.entrenos.account.service.PasswordResetService;
import cl.entrenos.account.service.RegistrationPasswordPolicy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    @GetMapping("/recuperar-contrasena")
    public String showRequestForm() {
        return "password-reset/request";
    }

    @PostMapping("/recuperar-contrasena")
    public String requestReset(@RequestParam(required = false) String email,
                               HttpServletRequest request, HttpServletResponse response) {
        setNoStoreHeaders(response);
        passwordResetService.requestReset(email, request.getRemoteAddr());
        return "password-reset/requested";
    }

    @GetMapping("/restablecer-contrasena")
    public String showResetForm(@RequestParam(required = false) String token,
                                Model model, HttpServletResponse response) {
        setNoStoreHeaders(response);
        if (!passwordResetService.isUsable(token)) {
            return "password-reset/unavailable";
        }
        PasswordResetForm form = new PasswordResetForm();
        form.setToken(token);
        model.addAttribute("form", form);
        return "password-reset/form";
    }

    @PostMapping("/restablecer-contrasena")
    public String resetPassword(@Valid @ModelAttribute("form") PasswordResetForm form,
                                BindingResult bindingResult, Model model, HttpServletResponse response) {
        setNoStoreHeaders(response);
        if (form.getNewPassword() != null
                && RegistrationPasswordPolicy.exceedsBcryptByteLimit(form.getNewPassword())) {
            bindingResult.rejectValue("newPassword", "password.tooLong",
                    RegistrationPasswordPolicy.BYTE_LENGTH_ERROR);
        }
        if (form.getNewPassword() != null && !form.getNewPassword().equals(form.getConfirmPassword())) {
            bindingResult.rejectValue("confirmPassword", "password.mismatch",
                    "Las contraseñas no coinciden.");
        }
        if (bindingResult.hasErrors()) {
            form.setNewPassword("");
            form.setConfirmPassword("");
            return "password-reset/form";
        }
        try {
            passwordResetService.resetPassword(form.getToken(), form.getNewPassword());
            model.addAttribute("reset", true);
        } catch (InvalidPasswordResetTokenException exception) {
            model.addAttribute("reset", false);
        } catch (IllegalArgumentException exception) {
            bindingResult.rejectValue("newPassword", "password.invalid", exception.getMessage());
            form.setNewPassword("");
            form.setConfirmPassword("");
            return "password-reset/form";
        }
        return "password-reset/result";
    }

    private static void setNoStoreHeaders(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}
