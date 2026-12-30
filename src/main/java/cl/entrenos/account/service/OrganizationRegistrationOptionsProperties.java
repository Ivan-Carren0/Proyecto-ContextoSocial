package cl.entrenos.account.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConfigurationProperties(prefix = "entrenos.organization-registration")
public class OrganizationRegistrationOptionsProperties {

    private List<String> organizationTypes = List.of(
            "Salud",
            "Municipal y servicios públicos",
            "Comunitarias, culturales, educativas y deportivas",
            "Fundaciones, ONG y clubes de personas mayores",
            "Otros servicios comunitarios"
    );

    public List<String> getOrganizationTypes() {
        return organizationTypes;
    }

    public void setOrganizationTypes(List<String> organizationTypes) {
        this.organizationTypes = List.copyOf(organizationTypes);
    }
}