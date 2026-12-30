package cl.entrenos.account.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

@Component
@ConfigurationProperties(prefix = "entrenos.registration")
public class RegistrationOptionsProperties {

    private List<String> personalGoalOptions = List.of();
    private List<String> communeOptions = List.of();

    public List<String> getPersonalGoalOptions() {
        return personalGoalOptions;
    }

    public void setPersonalGoalOptions(List<String> personalGoalOptions) {
        this.personalGoalOptions = normalizedOptions(personalGoalOptions);
    }

    public List<String> getCommuneOptions() {
        return communeOptions;
    }

    public void setCommuneOptions(List<String> communeOptions) {
        this.communeOptions = normalizedOptions(communeOptions);
    }

    private static List<String> normalizedOptions(List<String> options) {
        if (options == null) {
            return List.of();
        }
        return options.stream()
                .filter(Objects::nonNull)
                .map(String::strip)
                .filter(option -> !option.isEmpty())
                .distinct()
                .toList();
    }
}
