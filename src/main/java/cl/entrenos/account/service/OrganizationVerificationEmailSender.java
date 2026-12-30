package cl.entrenos.account.service;

import cl.entrenos.activity.domain.OrganizationVerificationState;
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
public class OrganizationVerificationEmailSender {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(OrganizationVerificationEmailSender.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public OrganizationVerificationEmailSender(
            JavaMailSender mailSender,
            @Value("${entrenos.mail.from:}") String fromAddress) {

        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendResult(Result event) {

        SimpleMailMessage message = new SimpleMailMessage();

        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress);
        }
        message.setTo(event.email());

        switch (event.state()) {
            case VERIFIED -> {

                message.setSubject("Organización aprobada");

                message.setText("""
                        Hola, tu organización ha sido aprobada correctamente.

                        Ya puedes iniciar sesión y acceder a las
                        funcionalidades de organizaciones verificadas.

                        Saludos!
                        Equipo EntreNos.
                        """);
            }

            case REJECTED -> {
                message.setSubject("Solicitud de registro rechazada");

                message.setText("""
                        Hola.
                        Tu solicitud de registro organizacional ha sido
                        rechazada tras la revisión administrativa.

                        Tu cuenta no ha sido activada.

                        Equipo EntreNos.
                        """);
            }

            case REVOKED -> {
                message.setSubject("Verificación organizacional revocada");

                message.setText("""
                        Hola.
                        La verificación de tu organización ha sido revocada.

                        Tu cuenta seguirá disponible, pero no podrás
                        publicar actividades ni novedades.
                        Además, tus actividades activas han sido canceladas.

                        Saludos.
                        Equipo EntreNos.
                        """);
            }

            default -> { return; }
        }

        try {
            mailSender.send(message);
        } catch (MailException exception) {
            LOGGER.warn("No se pudo enviar el resultado de la verificación organizacional.");
        }
    }

    public record Result(String email, OrganizationVerificationState state) {
    }
}