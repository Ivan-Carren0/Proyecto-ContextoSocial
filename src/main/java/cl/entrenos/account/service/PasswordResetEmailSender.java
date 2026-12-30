package cl.entrenos.account.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;

@Component
public class PasswordResetEmailSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(PasswordResetEmailSender.class);

    private final JavaMailSender mailSender;
    private final String baseUrl;
    private final String fromAddress;
    private final Duration tokenTtl;

    public PasswordResetEmailSender(JavaMailSender mailSender,
                                    @Value("${entrenos.app.base-url}") String baseUrl,
                                    @Value("${entrenos.mail.from:}") String fromAddress,
                                    @Value("${entrenos.access.password-reset-token-ttl:PT30M}") Duration tokenTtl) {
        this.mailSender = mailSender;
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.fromAddress = fromAddress;
        this.tokenTtl = tokenTtl;
    }

    public void send(String recipient, String rawToken) {
        Runnable delivery = () -> sendAndReportFailure(recipient, rawToken);
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delivery.run();
                }
            });
        } else {
            delivery.run();
        }
    }

    private void sendAndReportFailure(String recipient, String rawToken) {
        String link = baseUrl + "/restablecer-contrasena?token=" + rawToken;
        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress);
        }
        message.setTo(recipient);
        message.setSubject("Recupera tu contraseña de EntreNos");
        message.setText("Hola,\n\nPara establecer una nueva contraseña en EntreNos, abre este enlace de un solo uso:\n"
                + link + "\n\nEl enlace vence en " + tokenTtl.toMinutes()
                + " minutos. Si no solicitaste este cambio, puedes ignorar este correo.");
        try {
            mailSender.send(message);
        } catch (MailException exception) {
            LOGGER.warn("No se pudo despachar el correo de recuperación después del commit ({})",
                    exception.getClass().getSimpleName());
        }
    }

    private static String stripTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "http://localhost:8080";
        }
        return url.replaceAll("/+$", "");
    }
}
