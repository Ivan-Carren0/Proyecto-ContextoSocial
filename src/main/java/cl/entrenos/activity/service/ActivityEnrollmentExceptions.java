package cl.entrenos.activity.service;

public final class ActivityEnrollmentExceptions {

    private ActivityEnrollmentExceptions() {
    }

    public static final class AccountNotEligibleException extends RuntimeException {
        public AccountNotEligibleException() {
            super("Se requiere una cuenta personal activa, verificada y aprobada.");
        }
    }

    public static final class ActivityNotPublishedException extends RuntimeException {
        public ActivityNotPublishedException() {
            super("La actividad no está publicada.");
        }
    }

    public static final class ActivityCancelledException extends RuntimeException {
        public ActivityCancelledException() {
            super("La actividad ya fue cancelada y no admite cambios de inscripción.");
        }
    }

    public static final class EnrollmentNotFoundException extends RuntimeException {
        public EnrollmentNotFoundException() {
            super("No se encontró la inscripción de la persona para esta actividad.");
        }
    }

    public static final class ActivityFullException extends RuntimeException {
        public ActivityFullException() {
            super("La actividad no tiene cupos disponibles.");
        }
    }

    public static final class RegistrationClosedException extends RuntimeException {
        public RegistrationClosedException() {
            super("El plazo de inscripción para esta actividad terminó.");
        }
    }

    public static final class CancellationClosedException extends RuntimeException {
        public CancellationClosedException() {
            super("El plazo para cancelar la participación terminó.");
        }
    }

    public static final class InvalidActivityIdentifierException extends RuntimeException {
        public InvalidActivityIdentifierException() {
            super("El identificador de actividad no es válido.");
        }
    }
}
