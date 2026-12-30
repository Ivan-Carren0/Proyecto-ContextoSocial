package cl.entrenos.account.service;

public class InvalidPersonProfileException extends RuntimeException {

    private final String field;

    public InvalidPersonProfileException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
