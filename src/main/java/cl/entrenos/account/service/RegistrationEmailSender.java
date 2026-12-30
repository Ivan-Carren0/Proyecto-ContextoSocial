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
public class RegistrationEmailSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(RegistrationEmailSender.class);

    private final JavaMailSender mailSender;
    private final String baseUrl;
    private final String fromAddress;
    private final Duration tokenTtl;

    public RegistrationEmailSender(JavaMailSender mailSender,
                                   @Value("${entrenos.app.base-url}") String baseUrl,
                                   @Value("${entrenos.mail.from:}") String fromAddress,
                                   @Value("${entrenos.registration.verification-token-ttl:PT24H}") Duration tokenTtl) {
        this.mailSender = mailSender;
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.fromAddress = fromAddress;
        this.tokenTtl = tokenTtl;
    }

    public void sendVerification(String recipient, String rawToken) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        sendImmediately(recipient, rawToken);
                    } catch (RegistrationEmailDeliveryException exception) {
                        Throwable cause = exception.getCause();
                        String errorType = cause == null ? "unknown" : cause.getClass().getSimpleName();
                        LOGGER.warn("No se pudo despachar el correo de verificación después del commit ({})", errorType);
                        throw exception;
                    }
                }
            });
            return;
        }
        sendImmediately(recipient, rawToken);
    }

    private void sendImmediately(String recipient, String rawToken) {
        String link = baseUrl + "/registro/verificar?token=" + rawToken;
        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress);
        }
        message.setTo(recipient);
        message.setSubject("Verifica tu correo en EntreNos");
        message.setText("Hola,\n\nPara confirmar tu correo electrónico en EntreNos, abre este enlace de un solo uso:\n"
                + link + "\n\nEl enlace vence en " + tokenTtl.toHours()
                + " horas. Si no solicitaste esta cuenta, puedes ignorar este correo.");
        try {
            mailSender.send(message);
        } catch (MailException exception) {
            throw new RegistrationEmailDeliveryException(exception);
        }
    }

    private static String stripTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "http://localhost:8080";
        }
        return url.replaceAll("/+$", "");
    }
}
