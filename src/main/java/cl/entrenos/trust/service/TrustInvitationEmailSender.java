package cl.entrenos.trust.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class TrustInvitationEmailSender {

    private final JavaMailSender mailSender;
    private final String baseUrl;
    private final String fromAddress;

    public TrustInvitationEmailSender(
            JavaMailSender mailSender,
            @Value("${entrenos.app.base-url}") String baseUrl,
            @Value("${entrenos.mail.from:}") String fromAddress) {

        this.mailSender = mailSender;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.fromAddress = fromAddress;
    }

    public boolean send(String recipient, String rawToken) {

        String link = baseUrl
                + "/trust/invitations/" + rawToken;

        SimpleMailMessage message = new SimpleMailMessage();

        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress);
        }

        message.setTo(recipient);
        message.setSubject("Invitación de confianza en EntreNos");

        message.setText("""
                Hola,

                Has recibido una invitación para convertirte
                en una persona de confianza en EntreNos.

                Para consultar y responder la invitación, abre:

                """ + link + """


                Debes iniciar sesión con el correo que recibió
                esta invitación.

                Si todavía no tienes cuenta, regístrate y vuelve
                a abrir el enlace después de iniciar sesión.

                La invitación vence a los siete días desde su creación.
                Puedes ignorar este correo si no deseas aceptarla.
                """);

        try {

            mailSender.send(message);
            return true;

        } catch (MailException exception) {

            return false;
        }
    }
}