package cl.entrenos.activity.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.account.service.RegistrationOptionsProperties;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityStatus;
import cl.entrenos.activity.domain.OrganizationPost;
import cl.entrenos.activity.domain.OrganizationPostCategory;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.activity.persistence.OrganizationPostRepository;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
public class OrganizationPostService {

    private final AccountRepository accountRepository;
    private final OrganizationProfileRepository profileRepository;
    private final ActivityRepository activityRepository;
    private final OrganizationPostRepository postRepository;
    private final RegistrationOptionsProperties registrationOptions;
    private final OrganizationPostHighlightPolicy highlightPolicy;
    private final Clock clock;

    public OrganizationPostService(
            AccountRepository accountRepository,
            OrganizationProfileRepository profileRepository,
            ActivityRepository activityRepository,
            OrganizationPostRepository postRepository,
            RegistrationOptionsProperties registrationOptions,
            OrganizationPostHighlightPolicy highlightPolicy,
            Clock clock) {

        this.accountRepository = accountRepository;
        this.profileRepository = profileRepository;
        this.activityRepository = activityRepository;
        this.postRepository = postRepository;
        this.registrationOptions = registrationOptions;
        this.highlightPolicy = highlightPolicy;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<OrganizationPostView> getFeed() {

        OffsetDateTime now = OffsetDateTime.now(clock);

        return postRepository.findVisiblePosts(
                        OrganizationVerificationState.VERIFIED,
                        AccountStatus.ACTIVE,
                        ActivityStatus.PUBLISHED,
                        now.plusHours(2)
                )
                .stream()
                .filter(post -> post.isVisibleAt(now))
                .map(post -> toView(post, now))
                .sorted(
                        Comparator.comparing(
                                OrganizationPostView::highlighted
                        ).reversed()
                )
                .toList();
    }

    @Transactional(readOnly = true)
    public List<OrganizationPostView> getMyPosts(String email) {

        OrganizationContext context =
                requireOrganization(email, false, false);

        OffsetDateTime now = OffsetDateTime.now(clock);

        return postRepository
                .findByOrganization_AccountIdOrderByPublishedAtDesc(
                        context.account().getId()
                )
                .stream()
                .map(post -> toView(post, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrganizationPostView getMyPost(
            String email,
            UUID postId) {

        OrganizationContext context =
                requireOrganization(email, false, false);

        OrganizationPost post = postRepository
                .findByIdAndOrganization_AccountId(
                        postId,
                        context.account().getId()
                )
                .orElseThrow(OrganizationPostNotFoundException::new);

        return toView(post, OffsetDateTime.now(clock));
    }

    @Transactional(readOnly = true)
    public boolean canPublish(String email) {

        OrganizationContext context =
                requireOrganization(email, false, false);

        return context.profile().getVerificationState()
                == OrganizationVerificationState.VERIFIED;
    }

    @Transactional(readOnly = true)
    public boolean canHighlight(String email) {

        OrganizationContext context =
                requireOrganization(email, false, false);

        return context.profile().getVerificationState()
                == OrganizationVerificationState.VERIFIED
                && highlightPolicy.allows(
                context.profile().getOrgType()
        );
    }

    @Transactional(readOnly = true)
    public List<ActivityOption> getPublishableActivities(
            String email) {

        OrganizationContext context =
                requireOrganization(email, false, true);

        OffsetDateTime minimumStart =
                OffsetDateTime.now(clock).plusHours(2);

        return activityRepository
                .findByCreator_IdAndStatus(
                        context.account().getId(),
                        ActivityStatus.PUBLISHED
                )
                .stream()
                .filter(activity ->
                        activity.getStartsAt().isAfter(minimumStart))
                .sorted(
                        Comparator.comparing(Activity::getStartsAt)
                )
                .map(activity -> new ActivityOption(
                        activity.getId(),
                        activity.getTitle(),
                        activity.getStartsAt(),
                        activity.getLocation()
                ))
                .toList();
    }

    public List<String> getCommuneOptions() {
        return registrationOptions.getCommuneOptions();
    }

    @Transactional
    public UUID create(
            String email,
            OrganizationPostCommand command) {

        OrganizationContext context =
                requireOrganization(email, true, true);

        ValidatedPost validated = validate(command);

        Activity activity = requireOwnedActivity(
                validated.activityId(),
                context.account().getId()
        );

        validateActivityContent(activity, validated);

        OffsetDateTime now = OffsetDateTime.now(clock);

        validatePublishableActivity(activity, now);

        OrganizationPost post = new OrganizationPost(
                context.profile(),
                activity,
                validated.category(),
                validated.title(),
                validated.body(),
                validated.commune(),
                now
        );

        return postRepository.saveAndFlush(post).getId();
    }

    @Transactional
    public void update(
            String email,
            UUID postId,
            OrganizationPostCommand command) {

        OrganizationContext context =
                requireOrganization(email, true, true);

        ValidatedPost validated = validate(command);

        Activity activity = requireOwnedActivity(
                validated.activityId(),
                context.account().getId()
        );

        OrganizationPost post = postRepository
                .findOwnedPostForUpdate(
                        postId,
                        context.account().getId()
                )
                .orElseThrow(OrganizationPostNotFoundException::new);

        if (!post.getActivity().getId()
                .equals(validated.activityId())) {

            throw new InvalidOrganizationPostException(
                    "activityId",
                    "No puedes cambiar la actividad asociada a una novedad."
            );
        }

        validateActivityContent(activity, validated);

        OffsetDateTime now = OffsetDateTime.now(clock);

        validatePublishableActivity(activity, now);

        post.updateDetails(
                validated.category(),
                validated.title(),
                validated.body(),
                validated.commune(),
                now
        );
    }

    @Transactional
    public void setHighlighted(
            String email,
            UUID postId,
            boolean highlighted) {

        OrganizationContext context =
                requireOrganization(email, true, true);

        if (!highlightPolicy.allows(
                context.profile().getOrgType())) {

            throw new AccessDeniedException(
                    "El tipo de organización no está autorizado "
                            + "para destacar publicaciones."
            );
        }

        UUID organizationId = context.account().getId();

        UUID activityId = postRepository
                .findOwnedActivityId(postId, organizationId)
                .orElseThrow(OrganizationPostNotFoundException::new);

        Activity activity = requireOwnedActivity(
                activityId,
                organizationId
        );

        OrganizationPost post = postRepository
                .findOwnedPostForUpdate(
                        postId,
                        organizationId
                )
                .orElseThrow(OrganizationPostNotFoundException::new);

        OffsetDateTime now = OffsetDateTime.now(clock);

        validatePublishableActivity(activity, now);

        post.changeHighlight(highlighted, now);
    }

    @Transactional
    public void withdraw(
            String email,
            UUID postId) {

        OrganizationContext context =
                requireOrganization(email, true, false);

        OrganizationPost post = postRepository
                .findOwnedPostForUpdate(
                        postId,
                        context.account().getId()
                )
                .orElseThrow(OrganizationPostNotFoundException::new);

        postRepository.delete(post);
    }

    @Transactional
    public void refreshExpirationForActivity(UUID activityId) {

        activityRepository.findByIdForUpdate(activityId)
                .orElseThrow(() ->
                        new InvalidOrganizationPostException(
                                "activityId",
                                "La actividad no existe."
                        )
                );

        postRepository.findByActivityIdForUpdate(activityId)
                .forEach(OrganizationPost::synchronizeExpiration);
    }

    private OrganizationContext requireOrganization(
            String email,
            boolean lock,
            boolean requireVerified) {

        Account candidate = accountRepository
                .findByEmailNormalized(
                        EmailAddressNormalizer.normalize(email)
                )
                .orElseThrow(() -> new AccessDeniedException(
                        "Cuenta organizacional no disponible."
                ));

        Account account = lock
                ? accountRepository
                .findByIdForUpdate(candidate.getId())
                .orElseThrow(() -> new AccessDeniedException(
                        "Cuenta organizacional no disponible."
                ))
                : candidate;

        if (account.getAccountType() != AccountType.ORGANIZATION
                || !account.isEligibleForAccess()) {

            throw new AccessDeniedException(
                    "Se requiere una cuenta organizacional activa."
            );
        }

        OrganizationProfile profile = lock
                ? profileRepository
                .findByAccountIdForUpdate(account.getId())
                .orElseThrow(() -> new AccessDeniedException(
                        "Perfil organizacional no disponible."
                ))
                : profileRepository
                .findById(account.getId())
                .orElseThrow(() -> new AccessDeniedException(
                        "Perfil organizacional no disponible."
                ));

        if (requireVerified
                && profile.getVerificationState()
                != OrganizationVerificationState.VERIFIED) {

            throw new AccessDeniedException(
                    "La organización debe estar verificada para publicar novedades."
            );
        }

        return new OrganizationContext(account, profile);
    }

    private Activity requireOwnedActivity(
            UUID activityId,
            UUID organizationId) {

        return activityRepository
                .findOwnedActivityForUpdate(
                        activityId,
                        organizationId
                )
                .orElseThrow(() ->
                        new InvalidOrganizationPostException(
                                "activityId",
                                "Selecciona una actividad válida de tu organización."
                        )
                );
    }

    private void validatePublishableActivity(
            Activity activity,
            OffsetDateTime now) {

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {

            throw new InvalidOrganizationPostException(
                    "activityId",
                    "La actividad seleccionada no está publicada."
            );
        }

        if (!activity.getStartsAt().isAfter(now.plusHours(2))) {

            throw new InvalidOrganizationPostException(
                    "activityId",
                    "Deben faltar más de dos horas para el inicio de la actividad."
            );
        }
    }

    private void validateActivityContent(
            Activity activity,
            ValidatedPost post) {

        String description = activity.getDescription() == null
                ? ""
                : activity.getDescription();

        String activityContent =
                activity.getTitle() + " "
                        + description + " "
                        + activity.getLocation();

        OrganizationPostContentPolicy.validate(
                "activityId",
                activityContent
        );

        OrganizationPostContentPolicy.validate(
                "body",
                post.title() + " "
                        + post.body() + " "
                        + activityContent
        );
    }

    private ValidatedPost validate(
            OrganizationPostCommand command) {

        if (command == null || command.activityId() == null) {

            throw new InvalidOrganizationPostException(
                    "activityId",
                    "Selecciona una actividad."
            );
        }

        if (command.category() == null) {

            throw new InvalidOrganizationPostException(
                    "category",
                    "Selecciona una categoría."
            );
        }

        String title = required(
                command.title(),
                "title",
                "Ingresa un título para la novedad.",
                150
        );

        String body = required(
                command.body(),
                "body",
                "Ingresa el contenido de la novedad.",
                2000
        );

        String commune = required(
                command.commune(),
                "commune",
                "Selecciona una comuna.",
                100
        );

        if (!registrationOptions.getCommuneOptions()
                .contains(commune)) {

            throw new InvalidOrganizationPostException(
                    "commune",
                    "Selecciona una comuna disponible."
            );
        }

        OrganizationPostContentPolicy.validate(
                "body",
                title + " " + body
        );

        return new ValidatedPost(
                command.activityId(),
                command.category(),
                title,
                body,
                commune
        );
    }

    private String required(
            String value,
            String field,
            String message,
            int maxLength) {

        if (value == null || value.isBlank()) {

            throw new InvalidOrganizationPostException(
                    field,
                    message
            );
        }

        String normalized = value.strip();

        if (normalized.length() > maxLength) {

            throw new InvalidOrganizationPostException(
                    field,
                    "El campo no puede superar "
                            + maxLength + " caracteres."
            );
        }

        return normalized;
    }

    private OrganizationPostView toView(
            OrganizationPost post,
            OffsetDateTime now) {

        OrganizationProfile organization =
                post.getOrganization();

        Activity activity = post.getActivity();

        boolean visible = post.isVisibleAt(now);

        boolean highlighted = visible
                && post.isHighlighted()
                && highlightPolicy.allows(
                organization.getOrgType()
        );

        return new OrganizationPostView(
                post.getId(),
                organization.getAccountId(),
                organization.getLegalName(),
                organization.getOrgType(),
                activity.getId(),
                activity.getTitle(),
                post.getCategory(),
                post.getTitle(),
                post.getBody(),
                post.getCommune(),
                activity.getLocation(),
                activity.getStartsAt(),
                post.getPublishedAt(),
                post.getEffectiveExpiresAt(),
                highlighted,
                visible
        );
    }

    private record OrganizationContext(
            Account account,
            OrganizationProfile profile
    ) {
    }

    private record ValidatedPost(
            UUID activityId,
            OrganizationPostCategory category,
            String title,
            String body,
            String commune
    ) {
    }

    public record ActivityOption(
            UUID id,
            String title,
            OffsetDateTime startsAt,
            String location
    ) {
    }
}