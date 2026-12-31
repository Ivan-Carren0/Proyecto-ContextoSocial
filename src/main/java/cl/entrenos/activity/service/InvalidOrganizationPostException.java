package cl.entrenos.activity.service;

public class InvalidOrganizationPostException extends RuntimeException {

    private final String field;

    public InvalidOrganizationPostException(String field, String message) {
        super(message);
        this.field = field;
    }
    public String getField() { return field; }
}