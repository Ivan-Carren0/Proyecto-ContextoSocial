package cl.entrenos.account.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class PersonProfileNotFoundException extends RuntimeException {

    public PersonProfileNotFoundException() {
        super("El perfil personal no está disponible.");
    }
}
