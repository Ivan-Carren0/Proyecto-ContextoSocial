package cl.entrenos.account.service;

public class InvalidPasswordResetTokenException extends RuntimeException {

    public InvalidPasswordResetTokenException() {
        super("El enlace de recuperación no está disponible.");
    }
}
