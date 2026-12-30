package cl.entrenos.account.web;

import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.service.PersonProfileView;
import cl.entrenos.account.service.UpdatePersonProfileCommand;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Set;

public class PersonProfileForm {

    @NotBlank(message = "Ingresa tu nombre.")
    @Size(max = 100, message = "El nombre no puede superar 100 caracteres.")
    private String displayName;

    @NotNull(message = "Ingresa tu año de nacimiento.")
    @Min(value = 1, message = "Ingresa un año de nacimiento válido.")
    private Integer birthYear;

    @Size(max = 120, message = "El objetivo no puede superar 120 caracteres.")
    private String personalGoal;

    @Size(max = 100, message = "La comuna no puede superar 100 caracteres.")
    private String commune;

    @Size(max = 6, message = "Selecciona hasta seis intereses.")
    private Set<String> interests = new LinkedHashSet<>();

    @NotNull(message = "Selecciona un tamaño de texto.")
    private TextSize textSize = TextSize.STANDARD;

    @Size(max = 2000, message = "Las necesidades de apoyo no pueden superar 2000 caracteres.")
    private String supportNeeds;

    private boolean locationEnabled;

    private BigDecimal approximateLatitude;

    private BigDecimal approximateLongitude;

    public static PersonProfileForm from(PersonProfileView profile) {
        PersonProfileForm form = new PersonProfileForm();
        form.setDisplayName(profile.displayName());
        form.setBirthYear(profile.birthYear());
        form.setPersonalGoal(profile.personalGoal());
        form.setCommune(profile.commune());
        form.setInterests(profile.interests());
        form.setTextSize(profile.textSize());
        form.setSupportNeeds(profile.supportNeeds());
        form.setLocationEnabled(profile.locationEnabled());
        return form;
    }

    public UpdatePersonProfileCommand toCommand() {
        return new UpdatePersonProfileCommand(displayName, birthYear, personalGoal, commune, interests,
                textSize, supportNeeds, locationEnabled, approximateLatitude, approximateLongitude);
    }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public Integer getBirthYear() { return birthYear; }
    public void setBirthYear(Integer birthYear) { this.birthYear = birthYear; }
    public String getPersonalGoal() { return personalGoal; }
    public void setPersonalGoal(String personalGoal) { this.personalGoal = personalGoal; }
    public String getCommune() { return commune; }
    public void setCommune(String commune) { this.commune = commune; }
    public Set<String> getInterests() { return interests; }
    public void setInterests(Set<String> interests) {
        this.interests = interests == null ? new LinkedHashSet<>() : new LinkedHashSet<>(interests);
    }
    public TextSize getTextSize() { return textSize; }
    public void setTextSize(TextSize textSize) { this.textSize = textSize; }
    public String getSupportNeeds() { return supportNeeds; }
    public void setSupportNeeds(String supportNeeds) { this.supportNeeds = supportNeeds; }
    public boolean isLocationEnabled() { return locationEnabled; }
    public void setLocationEnabled(boolean locationEnabled) { this.locationEnabled = locationEnabled; }
    public BigDecimal getApproximateLatitude() { return approximateLatitude; }
    public void setApproximateLatitude(BigDecimal approximateLatitude) { this.approximateLatitude = approximateLatitude; }
    public BigDecimal getApproximateLongitude() { return approximateLongitude; }
    public void setApproximateLongitude(BigDecimal approximateLongitude) { this.approximateLongitude = approximateLongitude; }
}
