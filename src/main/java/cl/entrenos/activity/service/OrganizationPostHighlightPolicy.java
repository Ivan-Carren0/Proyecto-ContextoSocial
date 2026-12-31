package cl.entrenos.activity.service;

import cl.entrenos.account.service.OrganizationRegistrationOptionsProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConfigurationProperties(prefix = "entrenos.organization-posts.highlight")
public class OrganizationPostHighlightPolicy {

    private final OrganizationRegistrationOptionsProperties registrationOptions;
    private List<String> allowedOrganizationTypes = List.of(
            "Salud",
            "Municipal y servicios públicos"
    );

    public OrganizationPostHighlightPolicy(
            OrganizationRegistrationOptionsProperties registrationOptions) {
        this.registrationOptions = registrationOptions;
    }

    public boolean allows(String organizationType) {

        return organizationType != null
                && registrationOptions.getOrganizationTypes().contains(organizationType)
                && allowedOrganizationTypes.contains(organizationType);
    }

    public List<String> getAllowedOrganizationTypes() { return allowedOrganizationTypes; }

    public void setAllowedOrganizationTypes(
            List<String> allowedOrganizationTypes) {
        this.allowedOrganizationTypes = List.copyOf(allowedOrganizationTypes);
    }
}