package cl.entrenos.activity.service;

public final class ActivityManagementExceptions {
    private ActivityManagementExceptions() {
    }

    public static final class ActivityNotFoundException extends RuntimeException {
        public ActivityNotFoundException() { super("No se encontró la actividad solicitada."); }
    }

    public static final class ActivityNotEditableException extends RuntimeException {
        public ActivityNotEditableException() { super("La actividad ya no se puede editar."); }
    }

    public static final class CancellationClosedException extends RuntimeException {
        public CancellationClosedException() { super("El plazo para cancelar la actividad terminó."); }
    }

    public static final class CapacityBelowConfirmedException extends RuntimeException {
        public CapacityBelowConfirmedException() { super("Los cupos no pueden ser menores que las inscripciones confirmadas."); }
    }

    public static final class ParticipantRosterUnavailableException extends RuntimeException {
        public ParticipantRosterUnavailableException() { super("La lista de participantes está disponible para organizaciones."); }
    }
}
