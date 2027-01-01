package cl.entrenos.messaging.web;

import cl.entrenos.messaging.service.ConversationService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @GetMapping
    public ResponseEntity<List<ConversationService.ConversationView>> list(
            Authentication authentication,
            @RequestParam(defaultValue = "50") int limit) {
        return noStore(ResponseEntity.ok(conversationService.list(authentication.getName(), limit)));
    }

    @PostMapping
    public ResponseEntity<?> open(
            Authentication authentication,
            @RequestBody(required = false) OpenConversationRequest request) {
        if (request == null) {
            throw cl.entrenos.messaging.service.ConversationException.invalidRequest();
        }
        return noStore(ResponseEntity.ok(conversationService.open(
                authentication.getName(), request.otherPersonAccountId())));
    }

    @GetMapping("/{conversationId}/messages")
    public ResponseEntity<ConversationService.MessagePage> messages(
            Authentication authentication,
            @PathVariable UUID conversationId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return noStore(ResponseEntity.ok(conversationService.messages(
                authentication.getName(), conversationId, cursor, limit)));
    }

    @PostMapping("/{conversationId}/messages")
    public ResponseEntity<?> send(
            Authentication authentication,
            @PathVariable UUID conversationId,
            @RequestBody(required = false) SendMessageRequest request) {
        if (request == null) {
            throw cl.entrenos.messaging.service.ConversationException.invalidRequest();
        }
        return noStore(ResponseEntity.status(HttpStatus.CREATED).body(conversationService.send(
                authentication.getName(), conversationId, request.text())));
    }

    private static <T> ResponseEntity<T> noStore(ResponseEntity<T> response) {
        return ResponseEntity.status(response.getStatusCode())
                .headers(headers -> headers.setCacheControl(CacheControl.noStore()))
                .body(response.getBody());
    }

    public record OpenConversationRequest(UUID otherPersonAccountId) {
    }

    public record SendMessageRequest(String text) {
        @Override
        public String toString() {
            return "SendMessageRequest[text=<redacted>]";
        }
    }
}
