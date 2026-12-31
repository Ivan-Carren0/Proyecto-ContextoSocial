package cl.entrenos.activity.service;

import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.EnrollmentCancellationRecipientProjection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class EnrollmentRevocationEmailSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(EnrollmentRevocationEmailSender.class);

    private final ActivityEnrollmentRepository enrollmentRepository;
    private final JavaMailSender mailSender;
    private final String fromAddress;

    public EnrollmentRevocationEmailSender(
            ActivityEnrollmentRepository enrollmentRepository,
            JavaMailSender mailSender,
            @Value("${entrenos.mail.from:}") String fromAddress) {
        this.enrollmentRepository = enrollmentRepository;
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendCancellationNotice(OrganizationActivitiesCancelledEvent event) {
        if (event.activityIds().isEmpty()) {
            return;
        }

        Map<UUID, RecipientActivities> grouped = new LinkedHashMap<>();
        for (EnrollmentCancellationRecipientProjection row :
                enrollmentRepository.findConfirmedCancellationRecipients(event.activityIds())) {
            RecipientActivities recipient = grouped.computeIfAbsent(row.getPersonId(),
                    ignored -> new RecipientActivities(row.getEmail()));
            recipient.activityTitles().add(row.getActivityTitle());
        }

        int failures = 0;
        for (RecipientActivities recipient : grouped.values()) {
            try {
                mailSender.send(messageFor(recipient));
            } catch (MailException exception) {
                failures++;
            }
        }
        if (failures > 0) {
            LOGGER.warn("Fallaron {} de {} avisos de cancelación de actividad; se omitieron los datos de destinatarios.",
                    failures, grouped.size());
        }
    }

    private SimpleMailMessage messageFor(RecipientActivities recipient) {
        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress);
        }
        message.setTo(recipient.email());
        message.setSubject("Actividad cancelada");
        message.setText("""
                Hola.

                Se cancelaron las siguientes actividades en las que tenías una inscripción confirmada:

                %s

                Puedes consultar tus inscripciones en EntreNos.
                """.formatted(String.join("\n", recipient.activityTitles().stream()
                .map(title -> "- " + title)
                .toList())));
        return message;
    }

    private static final class RecipientActivities {
        private final String email;
        private final List<String> activityTitles = new ArrayList<>();

        private RecipientActivities(String email) {
            this.email = email;
        }

        private String email() {
            return email;
        }

        private List<String> activityTitles() {
            return activityTitles;
        }
    }
}
