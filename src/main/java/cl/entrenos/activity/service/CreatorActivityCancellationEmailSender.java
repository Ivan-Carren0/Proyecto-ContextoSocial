package cl.entrenos.activity.service;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Component
public class CreatorActivityCancellationEmailSender extends OncePerRequestFilter {
    private static final Logger LOGGER = LoggerFactory.getLogger(CreatorActivityCancellationEmailSender.class);
    private static final int CLAIM_BATCH_SIZE = 50;

    private final JavaMailSender mailSender;
    private final ActivityCancellationNoticeTransactions noticeTransactions;
    private final Clock clock;
    private final String fromAddress;

    public CreatorActivityCancellationEmailSender(
            JavaMailSender mailSender,
            ActivityCancellationNoticeTransactions noticeTransactions,
            Clock clock,
            @Value("${entrenos.mail.from:}") String fromAddress) {
        this.mailSender = mailSender;
        this.noticeTransactions = noticeTransactions;
        this.clock = clock;
        this.fromAddress = fromAddress;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendCancellationNotice(CreatorActivityCancelledEvent event) {
        if (!event.noticeIds().isEmpty()) {
            dispatchSafely();
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void retryPendingAfterStartup() {
        dispatchSafely();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return "OPTIONS".equalsIgnoreCase(request.getMethod())
                || path.startsWith("/js/")
                || path.startsWith("/css/")
                || path.startsWith("/images/")
                || path.equals("/favicon.ico");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } finally {
            dispatchSafely();
        }
    }

    private void dispatchSafely() {
        try {
            dispatchDueNotices();
        } catch (RuntimeException exception) {
            LOGGER.warn("No se pudo procesar la bandeja durable de cancelaciones ({}).",
                    exception.getClass().getSimpleName());
        }
    }

    private void dispatchDueNotices() {
        while (true) {
            OffsetDateTime now = nowUtc();
            var batch = noticeTransactions.claimDueBatch(now, CLAIM_BATCH_SIZE);
            if (batch.isEmpty()) {
                return;
            }
            for (ActivityCancellationNoticeTransactions.ClaimedNotice notice : batch) {
                try {
                    mailSender.send(messageFor(notice));
                    noticeTransactions.markSent(notice.id(), notice.leaseToken(), nowUtc());
                } catch (MailException exception) {
                    noticeTransactions.scheduleRetry(notice.id(), notice.leaseToken(), nowUtc());
                    LOGGER.warn("Falló un aviso de cancelación. Quedó pendiente para reintento.");
                }
            }
        }
    }

    private SimpleMailMessage messageFor(ActivityCancellationNoticeTransactions.ClaimedNotice notice) {
        SimpleMailMessage message = new SimpleMailMessage();
        if (fromAddress != null && !fromAddress.isBlank()) {
            message.setFrom(fromAddress);
        }
        message.setTo(notice.recipientEmail());
        message.setSubject("Actividad cancelada");
        message.setText("La actividad \"" + notice.activityTitle()
                + "\" fue cancelada. Puedes consultar tus inscripciones en EntreNos.");
        return message;
    }

    private OffsetDateTime nowUtc() {
        return OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
    }
}
