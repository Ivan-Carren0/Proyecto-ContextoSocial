package cl.entrenos.account.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Set;

public class RegistrationForm {

    @NotBlank(message = "Ingresa tu nombre.")
    @Size(max = 100, message = "El nombre no puede superar 100 caracteres.")
    private String displayName;

    @NotBlank(message = "Ingresa tu correo electrónico.")
    @Email(message = "Ingresa un correo electrónico válido.")
    @Size(max = 254, message = "El correo no puede superar 254 caracteres.")
    private String email;

    @NotBlank(message = "Crea una contraseña.")
    @Size(min = 8, max = 64, message = "La contraseña debe tener entre 8 y 64 caracteres.")
    private String password;

    @NotNull(message = "Ingresa tu año de nacimiento.")
    private Integer birthYear;

    @Size(max = 6, message = "Selecciona hasta seis intereses.")
    private Set<String> interests = new LinkedHashSet<>();

    @Size(max = 120, message = "El objetivo no puede superar 120 caracteres.")
    private String personalGoal;

    @Size(max = 100, message = "La comuna no puede superar 100 caracteres.")
    private String commune;

    private boolean locationEnabled;

    private BigDecimal approximateLatitude;

    private BigDecimal approximateLongitude;

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email == null ? null : email.strip();
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public Integer getBirthYear() {
        return birthYear;
    }

    public void setBirthYear(Integer birthYear) {
        this.birthYear = birthYear;
    }

    public Set<String> getInterests() {
        return interests;
    }

    public void setInterests(Set<String> interests) {
        this.interests = interests == null ? new LinkedHashSet<>() : new LinkedHashSet<>(interests);
    }

    public String getPersonalGoal() {
        return personalGoal;
    }

    public void setPersonalGoal(String personalGoal) {
        this.personalGoal = personalGoal;
    }

    public String getCommune() {
        return commune;
    }

    public void setCommune(String commune) {
        this.commune = commune;
    }

    public boolean isLocationEnabled() {
        return locationEnabled;
    }

    public void setLocationEnabled(boolean locationEnabled) {
        this.locationEnabled = locationEnabled;
    }

    public BigDecimal getApproximateLatitude() {
        return approximateLatitude;
    }

    public void setApproximateLatitude(BigDecimal approximateLatitude) {
        this.approximateLatitude = approximateLatitude;
    }

    public BigDecimal getApproximateLongitude() {
        return approximateLongitude;
    }

    public void setApproximateLongitude(BigDecimal approximateLongitude) {
        this.approximateLongitude = approximateLongitude;
    }
}
