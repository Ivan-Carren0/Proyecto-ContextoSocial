package cl.entrenos.emergency.service;

import cl.entrenos.emergency.persistence.EmergencyAlertDeliveryRepository;
import cl.entrenos.jobs.DispatchBudget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class EmergencyAlertDeliveryDispatcher {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmergencyAlertDeliveryDispatcher.class);
    private static final int MAX_BATCH_SIZE = 10;

    private final EmergencyAlertDeliveryRepository deliveryRepository;
    private final EmergencyAlertDeliveryTransactions transactions;
    private final EmergencyAlertEmailSender emailSender;
    private final Clock clock;
    private final int batchSize;

    public EmergencyAlertDeliveryDispatcher(EmergencyAlertDeliveryRepository deliveryRepository,
                                            EmergencyAlertDeliveryTransactions transactions,
                                            EmergencyAlertEmailSender emailSender,
                                            Clock clock,
                                            @Value("${entrenos.jobs.emergency-alert-dispatch.batch-size:2}") int batchSize) {
        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("El lote de avisos SOS debe estar entre 1 y 10.");
        }
        this.deliveryRepository = deliveryRepository;
        this.transactions = transactions;
        this.emailSender = emailSender;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    public DispatchResult dispatchDueBatch() {
        return dispatchDueBatch(batchSize, DispatchBudget.unbounded());
    }

    public DispatchResult dispatchDueBatch(int maxDeliveries) {
        return dispatchDueBatch(maxDeliveries, DispatchBudget.unbounded());
    }

    public DispatchResult dispatchDueBatch(DispatchBudget budget) {
        return dispatchDueBatch(batchSize, budget);
    }

    public DispatchResult dispatchDueBatch(int maxDeliveries, DispatchBudget budget) {
        if (maxDeliveries < 1) {
            throw new IllegalArgumentException("El lote SOS debe contener al menos una entrega.");
        }
        java.util.Objects.requireNonNull(budget, "budget");
        OffsetDateTime now = nowUtc();
        int escalated = transactions.reconcileDueDeadlines(now, 100);
        var ids = deliveryRepository.findDueIds(now,
                org.springframework.data.domain.PageRequest.of(0, Math.min(batchSize, maxDeliveries)));
        return dispatch(ids, escalated, budget);
    }

    public DispatchResult dispatchInitialAttemptForAlert(UUID alertId) {
        var ids = deliveryRepository.findInitialDueIdsForAlert(alertId, nowUtc(),
                org.springframework.data.domain.PageRequest.of(0, 1));
        return dispatch(ids, 0, DispatchBudget.forDuration(java.time.Duration.ofSeconds(55)));
    }

    private DispatchResult dispatch(java.util.List<UUID> ids, int escalated, DispatchBudget budget) {
        int sent = 0;
        int failed = 0;
        int claimed = 0;
        for (UUID id : ids) {
            if (!budget.canStartEmailAttempt()) {
                break;
            }
            var notice = transactions.claimOne(id, nowUtc());
            if (notice.isEmpty()) continue;
            claimed++;
            try {
                emailSender.send(notice.get().recipientEmail(), notice.get().alertId());
                transactions.markSent(notice.get().id(), notice.get().leaseToken(), nowUtc());
                sent++;
            } catch (MailException exception) {
                transactions.scheduleRetry(notice.get().id(), notice.get().leaseToken(), nowUtc());
                failed++;
                LOGGER.warn("Falló el envío de una notificación SOS. Se conserva para reintento.");
            }
        }
        return new DispatchResult(claimed, sent, failed, escalated);
    }

    private OffsetDateTime nowUtc() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    public record DispatchResult(int claimed, int sent, int failed, int escalated) { }
}
