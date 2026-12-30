package cl.entrenos.account.domain;

public enum TextSize {
    STANDARD("Estándar"),
    MEDIUM("Mediano"),
    LARGE("Grande");

    private final String label;

    TextSize(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
