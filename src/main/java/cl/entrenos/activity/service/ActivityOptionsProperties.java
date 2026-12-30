package cl.entrenos.activity.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

@Component
@ConfigurationProperties(prefix = "entrenos.activities")
public class ActivityOptionsProperties {

    private List<String> categoryOptions = List.of("Socialización");

    public List<String> getCategoryOptions() {
        return categoryOptions;
    }

    public void setCategoryOptions(List<String> categoryOptions) {
        this.categoryOptions = categoryOptions == null ? List.of() : categoryOptions.stream()
                .filter(Objects::nonNull)
                .map(String::strip)
                .filter(option -> !option.isEmpty())
                .distinct()
                .toList();
    }
}
