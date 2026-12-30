package cl.entrenos.account.service;

public class EmailAlreadyRegisteredException extends RegistrationException {

    public EmailAlreadyRegisteredException() {
        super("Ya existe una cuenta registrada con ese correo.");
    }
}
