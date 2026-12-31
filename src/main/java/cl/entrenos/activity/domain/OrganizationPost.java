package cl.entrenos.activity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "organization_post")
public class OrganizationPost {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private OrganizationProfile organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "activity_id", nullable = false)
    private Activity activity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrganizationPostCategory category;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false, length = 2000)
    private String body;

    @Column(nullable = false, length = 100)
    private String commune;

    @Column(nullable = false)
    private boolean highlighted;

    @Column(name = "published_at", nullable = false)
    private OffsetDateTime publishedAt;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected OrganizationPost() {
    }

    public OrganizationPost(
            OrganizationProfile organization,
            Activity activity,
            OrganizationPostCategory category,
            String title,
            String body,
            String commune,
            OffsetDateTime publishedAt) {

        if (!activity.getCreator().getId()
                .equals(organization.getAccountId())) {

            throw new IllegalArgumentException(
                    "La actividad debe pertenecer a la organización."
            );
        }

        if (organization.getVerificationState()
                != OrganizationVerificationState.VERIFIED) {

            throw new IllegalStateException(
                    "La organización debe estar verificada."
            );
        }

        this.id = UUID.randomUUID();
        this.organization = organization;
        this.activity = activity;
        this.highlighted = false;
        this.publishedAt = publishedAt;

        updateDetails(
                category,
                title,
                body,
                commune,
                publishedAt
        );
    }

    public void updateDetails(
            OrganizationPostCategory category,
            String title,
            String body,
            String commune,
            OffsetDateTime now) {

        if (organization.getVerificationState()
                != OrganizationVerificationState.VERIFIED) {

            throw new IllegalStateException(
                    "La organización debe estar verificada."
            );
        }

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {

            throw new IllegalStateException(
                    "La actividad debe estar publicada."
            );
        }

        if (!activity.getStartsAt().minusHours(2).isAfter(now)) {

            throw new IllegalStateException(
                    "No se puede publicar o editar una novedad cuando faltan "
                            + "dos horas o menos para la actividad."
            );
        }

        this.category = category;
        this.title = title;
        this.body = body;
        this.commune = commune;

        synchronizeExpiration();
    }

    public void changeHighlight(
            boolean highlighted,
            OffsetDateTime now) {

        if (!isVisibleAt(now)) {
            throw new IllegalStateException("Solo se puede modificar el destaque de una novedad vigente.");
        }
        this.highlighted = highlighted;
    }

    public void synchronizeExpiration() { this.expiresAt = getEffectiveExpiresAt(); }

    public boolean isVisibleAt(OffsetDateTime now) {

        return organization.getVerificationState()
                == OrganizationVerificationState.VERIFIED
                && activity.getCreator().isEligibleForAccess()
                && activity.getStatus() == ActivityStatus.PUBLISHED
                && getEffectiveExpiresAt().isAfter(now);
    }

    public UUID getId() { return id; }

    public OrganizationProfile getOrganization() { return organization; }

    public Activity getActivity() { return activity; }

    public OrganizationPostCategory getCategory() { return category; }

    public String getTitle() { return title; }

    public String getBody() { return body; }

    public String getCommune() { return commune; }

    public boolean isHighlighted() { return highlighted; }

    public OffsetDateTime getPublishedAt() { return publishedAt; }

    public OffsetDateTime getExpiresAt() { return expiresAt; }

    public OffsetDateTime getEffectiveExpiresAt() { return activity.getStartsAt().minusHours(2); }
}