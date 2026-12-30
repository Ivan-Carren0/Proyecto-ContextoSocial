package cl.entrenos.account.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AccountAccessController {

    @GetMapping("/cuenta/acceso")
    public String accessConfirmation() {
        return "account/access-confirmation";
    }
}
