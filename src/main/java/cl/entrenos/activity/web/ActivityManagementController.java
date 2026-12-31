package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivityManagementService;
import cl.entrenos.activity.service.ActivityManagementView;
import cl.entrenos.activity.service.ActivityParticipantView;
import cl.entrenos.activity.service.CreateActivityCommand;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/mi/actividades")
public class ActivityManagementController {
    private final ActivityManagementService managementService;

    public ActivityManagementController(ActivityManagementService managementService) {
        this.managementService = managementService;
    }

    @GetMapping
    public List<ActivityManagementView> ownActivities(Authentication authentication) {
        return managementService.getOwnActivities(authentication.getName());
    }

    @PutMapping("/{activityId}")
    public ActivityManagementView update(
            @PathVariable UUID activityId,
            @RequestBody CreateActivityCommand command,
            Authentication authentication) {
        return managementService.updateOwnActivity(authentication.getName(), activityId, command);
    }

    @PostMapping("/{activityId}/cancelacion")
    public ActivityManagementView cancel(
            @PathVariable UUID activityId,
            Authentication authentication) {
        return managementService.cancelOwnActivity(authentication.getName(), activityId);
    }

    @GetMapping("/{activityId}/participantes")
    public List<ActivityParticipantView> participants(
            @PathVariable UUID activityId,
            Authentication authentication) {
        return managementService.getOrganizationParticipants(authentication.getName(), activityId);
    }
}
