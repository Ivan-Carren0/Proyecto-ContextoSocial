package cl.entrenos.activity.web;

import cl.entrenos.activity.domain.OrganizationPostCategory;
import cl.entrenos.activity.service.InvalidOrganizationPostException;
import cl.entrenos.activity.service.OrganizationPostNotFoundException;
import cl.entrenos.activity.service.OrganizationPostService;
import cl.entrenos.activity.service.OrganizationPostView;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@Controller
public class OrganizationPostController {

    private static final String FORM_VIEW = "news/form";

    private static final String MANAGEMENT_REDIRECT =
            "redirect:/organizaciones/novedades";

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
                    .withZone(ZoneId.of("America/Santiago"));

    private final OrganizationPostService postService;

    public OrganizationPostController(
            OrganizationPostService postService) {

        this.postService = postService;
    }

    @GetMapping("/novedades")
    public String feed(Model model) {

        model.addAttribute("posts", postService.getFeed());

        return "news/feed";
    }

    @GetMapping("/organizaciones/novedades")
    public String management(
            Authentication authentication,
            Model model) {

        String email = authentication.getName();

        model.addAttribute(
                "posts",
                postService.getMyPosts(email)
        );

        model.addAttribute(
                "canPublish",
                postService.canPublish(email)
        );

        model.addAttribute(
                "canHighlight",
                postService.canHighlight(email)
        );

        return "news/management";
    }

    @GetMapping("/organizaciones/novedades/crear")
    public String showCreateForm(
            Authentication authentication,
            Model model) {

        model.addAttribute("form", new OrganizationPostForm());

        prepareCreateForm(authentication.getName(), model);

        return FORM_VIEW;
    }

    @PostMapping("/organizaciones/novedades")
    public String create(
            @Valid @ModelAttribute("form") OrganizationPostForm form,
            BindingResult bindingResult,
            Authentication authentication,
            Model model,
            RedirectAttributes redirectAttributes) {

        String email = authentication.getName();

        requirePublicationPermission(email);

        if (!bindingResult.hasErrors()) {

            try {

                postService.create(email, form.toCommand());

                redirectAttributes.addFlashAttribute(
                        "successMessage",
                        "La novedad se publicó correctamente."
                );

                return MANAGEMENT_REDIRECT;

            } catch (InvalidOrganizationPostException exception) {

                bindingResult.rejectValue(
                        exception.getField(),
                        "post.invalid",
                        exception.getMessage()
                );
            }
        }

        prepareCreateForm(email, model);

        return FORM_VIEW;
    }

    @GetMapping("/organizaciones/novedades/{postId}/editar")
    public String showEditForm(
            @PathVariable UUID postId,
            Authentication authentication,
            Model model,
            RedirectAttributes redirectAttributes) {

        String email = authentication.getName();

        requirePublicationPermission(email);

        OrganizationPostView post =
                postService.getMyPost(email, postId);

        if (!post.visible()) {

            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    "La novedad ya no puede editarse."
            );

            return MANAGEMENT_REDIRECT;
        }

        model.addAttribute(
                "form",
                OrganizationPostForm.from(post)
        );

        prepareEditForm(post, model);

        return FORM_VIEW;
    }

    @PostMapping("/organizaciones/novedades/{postId}/editar")
    public String update(
            @PathVariable UUID postId,
            @Valid @ModelAttribute("form") OrganizationPostForm form,
            BindingResult bindingResult,
            Authentication authentication,
            Model model,
            RedirectAttributes redirectAttributes) {

        String email = authentication.getName();
        requirePublicationPermission(email);

        OrganizationPostView post =
                postService.getMyPost(email, postId);

        if (!bindingResult.hasErrors()) {
            try {

                postService.update(
                        email,
                        postId,
                        form.toCommand()
                );

                redirectAttributes.addFlashAttribute(
                        "successMessage",
                        "La novedad se actualizó correctamente."
                );

                return MANAGEMENT_REDIRECT;

            } catch (InvalidOrganizationPostException exception) {

                bindingResult.rejectValue(
                        exception.getField(),
                        "post.invalid",
                        exception.getMessage()
                );
            }
        }

        prepareEditForm(post, model);

        return FORM_VIEW;
    }

    @PostMapping("/organizaciones/novedades/{postId}/destacado")
    public String changeHighlight(
            @PathVariable UUID postId,
            @RequestParam("highlighted") boolean highlighted,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {

        String email = authentication.getName();

        try {

            postService.setHighlighted(
                    email,
                    postId,
                    highlighted
            );

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    highlighted
                            ? "La novedad se destacó correctamente."
                            : "La novedad dejó de estar destacada."
            );

        } catch (InvalidOrganizationPostException exception) {

            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        return MANAGEMENT_REDIRECT;
    }

    @PostMapping("/organizaciones/novedades/{postId}/retirar")
    public String withdraw(
            @PathVariable UUID postId,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {

        postService.withdraw(
                authentication.getName(),
                postId
        );

        redirectAttributes.addFlashAttribute(
                "successMessage",
                "La novedad fue retirada."
        );

        return MANAGEMENT_REDIRECT;
    }

    @ExceptionHandler(OrganizationPostNotFoundException.class)
    public ResponseEntity<Void> postNotFound() {

        return ResponseEntity.notFound().build();
    }

    private void prepareCreateForm(
            String email,
            Model model) {

        model.addAttribute("editing", false);

        model.addAttribute(
                "activityOptions",
                postService.getPublishableActivities(email)
                        .stream()
                        .map(activity -> new ActivitySelectOption(
                                activity.id(),
                                activity.title() + " — "
                                        + DATE_FORMAT.format(
                                        activity.startsAt()
                                )
                        ))
                        .toList()
        );

        prepareOptions(model);
    }

    private void prepareEditForm(
            OrganizationPostView post,
            Model model) {

        model.addAttribute("editing", true);
        model.addAttribute("editingPost", post);

        prepareOptions(model);
    }

    private void prepareOptions(Model model) {

        model.addAttribute(
                "categoryOptions",
                OrganizationPostCategory.values()
        );

        model.addAttribute(
                "communeOptions",
                postService.getCommuneOptions()
        );
    }

    private void requirePublicationPermission(String email) {

        if (!postService.canPublish(email)) {

            throw new AccessDeniedException(
                    "La organización debe estar verificada."
            );
        }
    }

    public record ActivitySelectOption(
            UUID id,
            String label
    ) {
    }
}