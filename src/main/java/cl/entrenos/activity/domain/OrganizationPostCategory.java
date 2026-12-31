package cl.entrenos.activity.domain;

public enum OrganizationPostCategory {

    VACUNACION_SALUD("Vacunación y salud"),
    BONOS_APOYOS("Bonos y apoyos"),
    ACTIVIDADES_SERVICIOS("Actividades y servicios");

    private final String label;

    OrganizationPostCategory(String label) { this.label = label; }

    public String getLabel() { return label; }
}