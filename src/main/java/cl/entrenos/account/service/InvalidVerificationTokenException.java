package cl.entrenos.account.service;

public class InvalidVerificationTokenException extends RuntimeException {

    public InvalidVerificationTokenException() {
        super("El enlace de verificación no es válido o ya venció.");
    }
}
