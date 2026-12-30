package cl.entrenos.account.service;

import java.nio.charset.StandardCharsets;

public final class RegistrationPasswordPolicy {

    public static final String BYTE_LENGTH_ERROR =
            "La contraseña supera el límite seguro de longitud.";

    private static final int BCRYPT_MAX_BYTES = 72;

    private RegistrationPasswordPolicy() {
    }

    public static boolean exceedsBcryptByteLimit(String password) {
        return password != null
                && password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
    }
}
