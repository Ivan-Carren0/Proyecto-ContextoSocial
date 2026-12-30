package cl.entrenos.account.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class OrganizationRegistrationForm {

    @NotBlank(message = "Ingresa el nombre de la organización.")
    @Size(max = 150)
    private String legalName;

    @NotBlank(message = "Ingresa el RUT de la organización.")
    @Size(max = 20)
    private String rut;

    @NotBlank(message = "Ingresa un correo electrónico.")
    @Email(message = "Ingresa un correo electrónico válido.")
    @Size(max = 254)
    private String email;

    @NotBlank(message = "Ingresa una contraseña.")
    @Size(min = 8, max = 64)
    private String password;

    @NotBlank(message = "Selecciona el tipo de organización.")
    @Size(max = 100)
    private String orgType;

    @NotBlank(message = "Ingresa el nombre de la persona responsable.")
    @Size(max = 150)
    private String responsibleName;

    public String getLegalName() { return legalName; }
    public void setLegalName(String legalName) { this.legalName = legalName; }

    public String getRut() { return rut; }
    public void setRut(String rut) { this.rut = rut; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email == null ? null : email.strip(); }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getOrgType() { return orgType; }
    public void setOrgType(String orgType) { this.orgType = orgType; }

    public String getResponsibleName() { return responsibleName; }
    public void setResponsibleName(String responsibleName) { this.responsibleName = responsibleName; }
}