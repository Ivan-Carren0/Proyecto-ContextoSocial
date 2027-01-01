package cl.entrenos.moderation.domain;

public enum ModerationReason {
    ACOSO_O_INTIMIDACION("Acoso o intimidación"),
    DISCRIMINACION_U_ODIO("Discriminación u odio"),
    AMENAZA_O_RIESGO_PARA_PARTICIPANTES("Amenaza o riesgo para participantes"),
    CONTENIDO_INAPROPIADO("Contenido inapropiado"),
    SPAM_O_PROMOCION_NO_AUTORIZADA("Spam o promoción no autorizada"),
    ESTAFA_O_FRAUDE("Estafa o fraude"),
    SUPLANTACION_O_DATOS_FALSOS("Suplantación o datos falsos"),
    INCUMPLIMIENTO_DE_NORMAS("Incumplimiento de normas"),
    OTROS("Otros");

    private final String label;

    ModerationReason(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
