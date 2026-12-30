package cl.entrenos.account.web;

import cl.entrenos.account.domain.ReviewDecision;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class ReviewDecisionForm {

    @NotNull(message = "Selecciona aprobar o rechazar.")
    private ReviewDecision decision;

    @NotBlank(message = "El motivo es obligatorio.")
    @Size(max = 500, message = "El motivo no puede superar 500 caracteres.")
    private String reason;

    public ReviewDecision getDecision() {
        return decision;
    }

    public void setDecision(ReviewDecision decision) {
        this.decision = decision;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
