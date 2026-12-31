package cl.entrenos.activity.web;

import cl.entrenos.activity.domain.OrganizationPostCategory;
import cl.entrenos.activity.service.OrganizationPostCommand;
import cl.entrenos.activity.service.OrganizationPostView;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public class OrganizationPostForm {

    @NotNull(message = "Selecciona una actividad.")
    private UUID activityId;

    @NotNull(message = "Selecciona una categoría.")
    private OrganizationPostCategory category;

    @NotBlank(message = "Ingresa un título.")
    @Size(max = 150)
    private String title;

    @NotBlank(message = "Ingresa el contenido de la novedad.")
    @Size(max = 2000)
    private String body;

    @NotBlank(message = "Selecciona una comuna.")
    @Size(max = 100)
    private String commune;

    public static OrganizationPostForm from(
            OrganizationPostView post) {

        OrganizationPostForm form = new OrganizationPostForm();

        form.setActivityId(post.activityId());
        form.setCategory(post.category());
        form.setTitle(post.title());
        form.setBody(post.body());
        form.setCommune(post.commune());

        return form;
    }

    public OrganizationPostCommand toCommand() {
        return new OrganizationPostCommand(activityId, category, title, body, commune);
    }

    public UUID getActivityId() { return activityId; }
    public void setActivityId(UUID activityId) { this.activityId = activityId; }

    public OrganizationPostCategory getCategory() { return category; }
    public void setCategory(OrganizationPostCategory category) { this.category = category; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public String getCommune() { return commune; }
    public void setCommune(String commune) { this.commune = commune; }
}