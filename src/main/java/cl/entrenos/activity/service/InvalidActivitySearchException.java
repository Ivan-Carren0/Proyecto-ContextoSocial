package cl.entrenos.activity.service;

public class InvalidActivitySearchException extends RuntimeException {

    private final String field;

    public InvalidActivitySearchException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
