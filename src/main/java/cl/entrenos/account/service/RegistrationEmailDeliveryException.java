package cl.entrenos.account.service;

public class RegistrationEmailDeliveryException extends RuntimeException {

    public RegistrationEmailDeliveryException(Throwable cause) {
        super("No se pudo enviar el correo de verificación.", cause);
    }
}
