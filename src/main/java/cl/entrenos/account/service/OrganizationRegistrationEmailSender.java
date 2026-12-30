package cl.entrenos.account.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrganizationRegistrationEmailSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(OrganizationRegistrationEmailSender.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public OrganizationRegistrationEmailSender(
            JavaMailSender mailSender,
            @Value("${entrenos.mail.from:}") String fromAddress) {

        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendConfirmation(Registered event) {

        SimpleMailMessage message = new SimpleMailMessage();

        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress);
        }

        message.setTo(event.email());
        message.setSubject("Solicitud de registro recibida - EntreNos");
        message.setText("""
                Hola, ya hemos recibido la solicitud de registro de tu organización.

                Tu cuenta se encuentra pendiente de revisión administrativa.
                El plazo informado de revisión es de hasta 2 días hábiles.

                Saludos!
                Equipo EntreNos.
                """);

        try {
            mailSender.send(message);
        } catch (MailException exception) {
            LOGGER.warn("No se pudo enviar la confirmación de registro.");
        }
    }

    public record Registered(String email) {
    }
}