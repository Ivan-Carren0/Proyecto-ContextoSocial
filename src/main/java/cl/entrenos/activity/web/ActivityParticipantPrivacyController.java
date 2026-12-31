package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityParticipantPrivacyService;
import cl.entrenos.activity.service.ActivityParticipantPrivacyView;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mi/privacidad-actividad")
public class ActivityParticipantPrivacyController {

    private final ActivityParticipantPrivacyService privacyService;

    public ActivityParticipantPrivacyController(ActivityParticipantPrivacyService privacyService) {
        this.privacyService = privacyService;
    }

    @GetMapping
    public ActivityParticipantPrivacyView getOwnPreferences(Authentication authentication) {
        return privacyService.getOwnPreferences(authentication.getName());
    }

    @PutMapping
    public ActivityParticipantPrivacyView updateOwnPreferences(
            @Valid @RequestBody ActivityParticipantPrivacyRequest request,
            Authentication authentication) {
        return privacyService.updateOwnPreferences(authentication.getName(),
                request.showPhotoInActivity(), request.showInterestsInActivity());
    }
}
