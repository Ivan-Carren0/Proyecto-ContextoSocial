package cl.entrenos.activity.service;

import cl.entrenos.jobs.DispatchBudget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
public class ActivityCancellationNoticeDispatcher {
    private static final Logger LOGGER = LoggerFactory.getLogger(ActivityCancellationNoticeDispatcher.class);
    private static final int MAX_BATCH_SIZE = 10;

    private final JavaMailSender mailSender;
    private final ActivityCancellationNoticeTransactions noticeTransactions;
    private final Clock clock;
    private final String fromAddress;
    private final Duration sentSnapshotRetention;
    private final int batchSize;

    public ActivityCancellationNoticeDispatcher(
            JavaMailSender mailSender,
            ActivityCancellationNoticeTransactions noticeTransactions,
            Clock clock,
            @Value("${entrenos.mail.from:}") String fromAddress,
            @Value("${entrenos.jobs.activity-cancellation-dispatch.batch-size:10}") int batchSize,
            @Value("${entrenos.jobs.activity-cancellation-dispatch.sent-snapshot-retention:P90D}")
            Duration sentSnapshotRetention) {
        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("El lote de avisos debe estar entre 1 y 10.");
        }
        if (sentSnapshotRetention.isNegative() || sentSnapshotRetention.isZero()) {
            throw new IllegalArgumentException("La retención de snapshots enviados debe ser positiva.");
        }
        this.mailSender = mailSender;
        this.noticeTransactions = noticeTransactions;
        this.clock = clock;
        this.fromAddress = fromAddress;
        this.batchSize = batchSize;
        this.sentSnapshotRetention = sentSnapshotRetention;
    }

    public DispatchResult dispatchOneBatch() {
        return dispatchOneBatch(batchSize, DispatchBudget.unbounded());
    }

    public DispatchResult dispatchOneBatch(int maxNotices) {
        return dispatchOneBatch(maxNotices, DispatchBudget.unbounded());
    }

    public DispatchResult dispatchOneBatch(DispatchBudget budget) {
        return dispatchOneBatch(batchSize, budget);
    }

    public DispatchResult dispatchOneBatch(int maxNotices, DispatchBudget budget) {
        if (maxNotices < 1) {
            throw new IllegalArgumentException("El lote de avisos debe contener al menos una fila.");
        }
        java.util.Objects.requireNonNull(budget, "budget");
        int boundedBatchSize = Math.min(batchSize, maxNotices);
        OffsetDateTime now = nowUtc();
        int claimed = 0;
        int sent = 0;
        int failed = 0;

        for (int index = 0; index < boundedBatchSize; index++) {
            if (!budget.canStartEmailAttempt()) {
                break;
            }
            var batch = noticeTransactions.claimDueBatch(nowUtc(), 1);
            if (batch.isEmpty()) {
                break;
            }
            ActivityCancellationNoticeTransactions.ClaimedNotice notice = batch.getFirst();
            claimed++;
            try {
                mailSender.send(messageFor(notice));
                noticeTransactions.markSent(notice.id(), notice.leaseToken(), nowUtc());
                sent++;
            } catch (MailException exception) {
                noticeTransactions.scheduleRetry(notice.id(), notice.leaseToken(), nowUtc());
                failed++;
                LOGGER.warn("Falló un aviso de cancelación. Quedó pendiente para reintento.");
            }
        }

        int redacted = noticeTransactions.redactSentSnapshotsBefore(
                now.minus(sentSnapshotRetention), batchSize);
        return new DispatchResult(claimed, sent, failed, redacted);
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

    public record DispatchResult(int claimed, int sent, int retried, int redacted) {
    }
}
