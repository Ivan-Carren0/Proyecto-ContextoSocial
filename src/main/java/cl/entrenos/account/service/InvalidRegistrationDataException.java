package cl.entrenos.account.service;

public class InvalidRegistrationDataException extends RuntimeException {

    private final String field;

    public InvalidRegistrationDataException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
