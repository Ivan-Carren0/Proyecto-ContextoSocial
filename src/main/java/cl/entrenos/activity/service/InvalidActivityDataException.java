package cl.entrenos.activity.service;

public class InvalidActivityDataException extends RuntimeException {

    private final String field;

    public InvalidActivityDataException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
