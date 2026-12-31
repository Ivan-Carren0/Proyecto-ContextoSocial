package cl.entrenos.activity.web;

import cl.entrenos.activity.service.CreateActivityCommand;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.math.BigDecimal;

public class ActivityCreationForm {

    @NotBlank(message = "Ingresa un título.")
    @Size(max = 120, message = "El título no puede superar 120 caracteres.")
    private String title;

    @NotBlank(message = "Selecciona una categoría.")
    @Size(max = 80, message = "La categoría no puede superar 80 caracteres.")
    private String category;

    @NotNull(message = "Ingresa la fecha de inicio.")
    private LocalDate date;

    @NotNull(message = "Ingresa la hora de inicio.")
    private LocalTime time;

    @NotBlank(message = "Ingresa el lugar de la actividad.")
    @Size(max = 200, message = "El lugar no puede superar 200 caracteres.")
    private String location;

    @Size(max = 100, message = "La comuna no puede superar 100 caracteres.")
    private String commune;

    private BigDecimal locationLatitude;

    private BigDecimal locationLongitude;

    @NotNull(message = "Ingresa la duración.")
    @Positive(message = "La duración debe ser mayor que cero.")
    private Integer durationMinutes;

    @NotNull(message = "Ingresa los cupos disponibles.")
    @Positive(message = "Los cupos deben ser mayores que cero.")
    private Integer capacity;

    @Size(max = 2000, message = "La descripción no puede superar 2000 caracteres.")
    private String description;

    @Size(max = 1000, message = "Las opciones de accesibilidad no pueden superar 1000 caracteres.")
    private String accessibilityOptions;

    public CreateActivityCommand toCommand() {
        return new CreateActivityCommand(title, category, date, time, location, durationMinutes,
                capacity, description, accessibilityOptions, commune, locationLatitude, locationLongitude);
    }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }
    public LocalTime getTime() { return time; }
    public void setTime(LocalTime time) { this.time = time; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getCommune() { return commune; }
    public void setCommune(String commune) { this.commune = commune; }
    public BigDecimal getLocationLatitude() { return locationLatitude; }
    public void setLocationLatitude(BigDecimal locationLatitude) { this.locationLatitude = locationLatitude; }
    public BigDecimal getLocationLongitude() { return locationLongitude; }
    public void setLocationLongitude(BigDecimal locationLongitude) { this.locationLongitude = locationLongitude; }
    public Integer getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
    public Integer getCapacity() { return capacity; }
    public void setCapacity(Integer capacity) { this.capacity = capacity; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getAccessibilityOptions() { return accessibilityOptions; }
    public void setAccessibilityOptions(String accessibilityOptions) { this.accessibilityOptions = accessibilityOptions; }
}
