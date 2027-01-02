package cl.entrenos.emergency.service;

import org.springframework.stereotype.Service;

/**
 * Drains every currently due durable delivery from the database outbox.
 * Each row is claimed by {@link EmergencyAlertDeliveryTransactions} before
 * SMTP is attempted, so another worker or the recovery job cannot start the
 * same logical delivery concurrently.
 */
@Service
public class EmergencyAlertDeliveryBatchProcessor {
    private final EmergencyAlertDeliveryDispatcher dispatcher;

    public EmergencyAlertDeliveryBatchProcessor(EmergencyAlertDeliveryDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    public DrainResult dispatchUntilIdle() {
        int batches = 0;
        int claimed = 0;
        int sent = 0;
        int failed = 0;
        int escalated = 0;
        while (true) {
            EmergencyAlertDeliveryDispatcher.DispatchResult result = dispatcher.dispatchDueBatch();
            batches++;
            claimed += result.claimed();
            sent += result.sent();
            failed += result.failed();
            escalated += result.escalated();
            if (result.claimed() == 0) {
                return new DrainResult(batches, claimed, sent, failed, escalated);
            }
        }
    }

    public record DrainResult(int batches, int claimed, int sent, int failed, int escalated) {
    }
}
