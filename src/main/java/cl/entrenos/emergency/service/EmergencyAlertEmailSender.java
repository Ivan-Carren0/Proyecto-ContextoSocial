package cl.entrenos.emergency.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class EmergencyAlertEmailSender {
    private final JavaMailSender mailSender;
    private final String baseUrl;
    private final String fromAddress;

    public EmergencyAlertEmailSender(JavaMailSender mailSender,
                                     @Value("${entrenos.app.base-url}") String baseUrl,
                                     @Value("${entrenos.mail.from:}") String fromAddress) {
        this.mailSender = mailSender;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.fromAddress = fromAddress;
    }

    public void send(String recipient, UUID alertId) {
        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.isBlank()) message.setFrom(fromAddress);
        message.setTo(recipient);
        message.setSubject("Ayuda de emergencia en EntreNos");
        message.setText("Una persona de tu red de confianza activó una alerta de emergencia.\n\n"
                + "Inicia sesión en EntreNos para revisar y responder. No abras una respuesta desde este correo.\n"
                + "Identificador de alerta: " + alertId + "\n"
                + baseUrl + "/login\n");
        mailSender.send(message);
    }
}
