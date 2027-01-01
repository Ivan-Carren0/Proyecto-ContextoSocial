package cl.entrenos.activity.web;

import cl.entrenos.account.service.PersonProfileService;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.service.ActivityManagementService;
import cl.entrenos.activity.service.ActivityManagementView;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Controller
@RequestMapping("/mis-actividades")
public class ActivityManagementPageController {

    private static final ZoneId SANTIAGO_ZONE =
            ZoneId.of("America/Santiago");

    private final ActivityManagementService managementService;

    private final PersonProfileService profileService;

    private final Clock clock;

    public ActivityManagementPageController(
            ActivityManagementService managementService,
            PersonProfileService profileService,
            Clock clock
    ) {

        this.managementService = managementService;
        this.profileService = profileService;
        this.clock = clock;
    }

    @GetMapping
    public String showOwnActivities(
            Authentication authentication,
            Model model,
            HttpServletResponse response
    ) {

        response.setHeader(
                "Cache-Control",
                "no-store, private"
        );

        response.setHeader(
                "Pragma",
                "no-cache"
        );

        String authenticatedEmail = authentication.getName();

        List<ActivityManagementView> activities =
                managementService.getOwnActivities(
                        authenticatedEmail
                );

        Instant now = clock.instant();

        List<ActivityCardView> activityCards = activities
                .stream()
                .map(activity -> toCardView(activity, now))
                .toList();

        long upcomingCount = activityCards.stream()
                .filter(ActivityCardView::upcoming)
                .count();

        long reminderCount = activityCards.stream()
                .filter(ActivityCardView::reminderDot)
                .count();

        String textSizeClass = "text-size-"
                + profileService
                .textSizeForViewer(authenticatedEmail)
                .name()
                .toLowerCase(Locale.ROOT);

        model.addAttribute(
                "textSizeClass",
                textSizeClass
        );

        model.addAttribute(
                "activities",
                activityCards
        );

        model.addAttribute(
                "upcomingCount",
                upcomingCount
        );

        model.addAttribute(
                "reminderCount",
                reminderCount
        );

        return "activity/management";
    }

    private ActivityCardView toCardView(
            ActivityManagementView activity,
            Instant now
    ) {

        OffsetDateTime localStartsAt = activity.startsAt()
                .atZoneSameInstant(SANTIAGO_ZONE)
                .toOffsetDateTime();

        Instant startsAt = activity.startsAt().toInstant();

        Instant endsAt = activity.startsAt()
                .plusMinutes(activity.durationMinutes())
                .toInstant();

        boolean published =
                activity.status() == ActivityStatus.PUBLISHED;

        boolean upcoming =
                published && startsAt.isAfter(now);

        boolean reminderDot =
                upcoming && activity.reminderDot();

        String statusLabel = resolveStatusLabel(
                activity.status(),
                startsAt,
                endsAt,
                now
        );

        return new ActivityCardView(
                activity.id(),
                activity.title(),
                activity.category(),
                localStartsAt,
                activity.durationMinutes(),
                activity.capacity(),
                activity.confirmedParticipants(),
                activity.availableSlots(),
                activity.location(),
                activity.commune(),
                statusLabel,
                published,
                upcoming,
                reminderDot
        );
    }

    private String resolveStatusLabel(
            ActivityStatus status,
            Instant startsAt,
            Instant endsAt,
            Instant now
    ) {

        if (status == ActivityStatus.CANCELLED) {
            return "Cancelada";
        }

        if (status == ActivityStatus.COMPLETED
                || !now.isBefore(endsAt)) {

            return "Finalizada";
        }

        if (!now.isBefore(startsAt)) {
            return "En curso";
        }

        return "Publicada";
    }

    public record ActivityCardView(
            UUID id,
            String title,
            String category,
            OffsetDateTime startsAt,
            int durationMinutes,
            int capacity,
            int confirmedParticipants,
            int availableSlots,
            String location,
            String commune,
            String statusLabel,
            boolean published,
            boolean upcoming,
            boolean reminderDot
    ) {
    }
}