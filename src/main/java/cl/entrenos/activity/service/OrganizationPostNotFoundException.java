package cl.entrenos.activity.service;

public class OrganizationPostNotFoundException extends RuntimeException {
    public OrganizationPostNotFoundException() { super("La novedad solicitada no existe o no está disponible."); }
}