package cl.entrenos.activity.web;

import cl.entrenos.activity.service.ActivitySearchCriteria;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public class ActivitySearchForm {

    @Size(max = 120, message = "La búsqueda no puede superar 120 caracteres.")
    private String q;

    @Size(max = 80, message = "La categoría no puede superar 80 caracteres.")
    private String category;

    private String date = "all";

    @Size(max = 100, message = "La comuna no puede superar 100 caracteres.")
    private String commune;

    @DecimalMin(value = "0.0", message = "La distancia debe ser igual o mayor que cero.")
    private BigDecimal nearKm;

    public String getQ() { return q; }
    public void setQ(String q) { this.q = q; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }
    public String getCommune() { return commune; }
    public void setCommune(String commune) { this.commune = commune; }
    public BigDecimal getNearKm() { return nearKm; }
    public void setNearKm(BigDecimal nearKm) { this.nearKm = nearKm; }

    public ActivitySearchCriteria toCriteria() {
        return new ActivitySearchCriteria(q, category, date, commune, nearKm);
    }
}
