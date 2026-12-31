package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityManagementService;
import cl.entrenos.activity.service.ActivityParticipantView;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/actividades/{activityId}/participantes")
public class ActivityParticipantRosterController {

    private final ActivityManagementService managementService;

    public ActivityParticipantRosterController(ActivityManagementService managementService) {
        this.managementService = managementService;
    }

    @GetMapping
    public List<ActivityParticipantView> participants(
            @PathVariable UUID activityId,
            Authentication authentication) {
        return managementService.getActivityParticipants(authentication.getName(), activityId);
    }
}
