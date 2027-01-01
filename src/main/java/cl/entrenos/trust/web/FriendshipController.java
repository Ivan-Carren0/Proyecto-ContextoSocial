package cl.entrenos.trust.web;

import cl.entrenos.trust.service.FriendshipService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/friendships")
public class FriendshipController {

    private final FriendshipService friendshipService;

    public FriendshipController(FriendshipService friendshipService) {
        this.friendshipService = friendshipService;
    }

    @ModelAttribute
    public void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @GetMapping("/requests")
    public List<FriendshipService.IncomingFriendshipRequest> incomingRequests(
            Authentication authentication
    ) {
        return friendshipService.getIncomingRequests(authentication.getName());
    }

    @PostMapping("/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public FriendshipService.FriendshipResult request(
            Authentication authentication,
            @Valid @RequestBody FriendshipRequest request
    ) {
        return friendshipService.request(
                authentication.getName(), request.recipientId());
    }

    @PostMapping("/{id}/decision")
    public FriendshipService.FriendshipResult decide(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody DecisionRequest request
    ) {
        return friendshipService.decide(
                authentication.getName(), id, request.decision());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        friendshipService.end(authentication.getName(), id);
    }

    public record FriendshipRequest(@NotNull UUID recipientId) {
    }

    public record DecisionRequest(
            @NotNull FriendshipService.FriendshipDecision decision
    ) {
    }
}
