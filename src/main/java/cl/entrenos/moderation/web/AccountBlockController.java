package cl.entrenos.moderation.web;

import cl.entrenos.moderation.service.AccountBlockService;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me/blocks")
public class AccountBlockController {

    private final AccountBlockService service;

    public AccountBlockController(AccountBlockService service) { this.service = service; }

    @ModelAttribute
    public void privateResponse(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @GetMapping
    public List<AccountBlockService.BlockView> list(Authentication authentication) {
        return service.list(authentication.getName());
    }

    @PostMapping("/{accountId}")
    public AccountBlockService.BlockView block(Authentication authentication, @PathVariable UUID accountId) {
        return service.block(authentication.getName(), accountId);
    }

    @DeleteMapping("/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(Authentication authentication, @PathVariable UUID accountId) {
        service.unblock(authentication.getName(), accountId);
    }
}
