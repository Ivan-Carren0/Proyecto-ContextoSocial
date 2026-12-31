package cl.entrenos.trust.web;

import cl.entrenos.trust.domain.TrustPermissionCategory;
import cl.entrenos.trust.service.TrustService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class TrustController {

    private final TrustService trustService;

    public TrustController(TrustService trustService) {
        this.trustService = trustService;
    }

    @ModelAttribute
    public void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @PostMapping("/trust/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public TrustService.InvitationResult invite(
            Authentication authentication,
            @RequestBody TrustService.InvitationCommand command) {

        return trustService.createInvitation(
                authentication.getName(), command);
    }

    @GetMapping("/trust/invitations")
    public List<TrustService.InvitationView> ownInvitations(
            Authentication authentication) {

        return trustService.getOwnInvitations(
                authentication.getName());
    }

    @GetMapping("/trust/invitations/{token}")
    public TrustService.ReceivedInvitationView receivedInvitation(
            Authentication authentication,
            @PathVariable String token) {

        return trustService.getReceivedInvitation(
                authentication.getName(), token);
    }

    @PostMapping("/trust/invitations/{id}/decision")
    public TrustService.DecisionResult respond(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestBody DecisionRequest request) {

        if (request == null || request.decision() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST);
        }

        return trustService.respond(
                authentication.getName(),
                id,
                request.token(),
                request.decision());
    }

    @GetMapping("/trust/relationships")
    public List<TrustService.RelationshipView> ownRelationships(
            Authentication authentication) {

        return trustService.getOwnRelationships(
                authentication.getName());
    }

    @GetMapping("/trust/relationships/incoming")
    public List<TrustService.RelationshipView> incomingRelationships(
            Authentication authentication) {

        return trustService.getIncomingRelationships(
                authentication.getName());
    }

    @GetMapping("/trust/relationships/{id}/permissions")
    public TrustService.RelationshipView getPermissions(
            Authentication authentication,
            @PathVariable UUID id) {

        return trustService.getPermissions(
                authentication.getName(), id);
    }

    @PatchMapping("/trust/relationships/{id}/permissions")
    public TrustService.RelationshipView updatePermissions(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestBody PermissionsRequest request) {

        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST);
        }

        return trustService.updatePermissions(
                authentication.getName(),
                id,
                request.permissions());
    }

    @DeleteMapping("/trust/relationships/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeRelationship(
            Authentication authentication,
            @PathVariable UUID id) {

        trustService.revokeRelationship(
                authentication.getName(), id);
    }

    @GetMapping("/trusted-view/{personId}/{category}")
    public Object trustedView(
            Authentication authentication,
            @PathVariable UUID personId,
            @PathVariable TrustPermissionCategory category) {

        return trustService.readTrustedView(
                authentication.getName(),
                personId,
                category);
    }

    public record DecisionRequest(
            String token,
            TrustService.InvitationDecision decision) {

        @Override
        public String toString() {
            return "DecisionRequest[redacted]";
        }
    }

    public record PermissionsRequest(
            Set<TrustPermissionCategory> permissions) {
    }
}