package cl.entrenos.emergency.worker;

import cl.entrenos.emergency.service.EmergencyAlertDeliveryBatchProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Separately supervised worker for the durable SOS outbox. It is disabled
 * unless the dedicated worker container enables the corresponding property.
 */
@Component
@ConditionalOnProperty(prefix = "entrenos.jobs.emergency-alert-worker", name = "enabled",
        havingValue = "true")
public class EmergencyAlertDeliveryWorker implements SmartLifecycle {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmergencyAlertDeliveryWorker.class);
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(25);

    private final EmergencyAlertDeliveryBatchProcessor processor;
    private final Duration idlePollInterval;
    private volatile boolean running;
    private volatile Thread workerThread;

    public EmergencyAlertDeliveryWorker(
            EmergencyAlertDeliveryBatchProcessor processor,
            @Value("${entrenos.jobs.emergency-alert-worker.idle-poll-interval:PT2S}")
            Duration idlePollInterval) {
        if (idlePollInterval.isNegative() || idlePollInterval.isZero()
                || idlePollInterval.toMillis() < 1) {
            throw new IllegalArgumentException("El intervalo de consulta del trabajador SOS debe ser positivo.");
        }
        this.processor = processor;
        this.idlePollInterval = idlePollInterval;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        workerThread = new Thread(this::pollOutbox, "entrenos-emergency-alert-worker");
        workerThread.setDaemon(false);
        workerThread.start();
    }

    private void pollOutbox() {
        LOGGER.info("Iniciando worker persistente SOS. Sondeo del outbox cada {} ms.",
                idlePollInterval.toMillis());
        try {
            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    EmergencyAlertDeliveryBatchProcessor.DrainResult result = processor.dispatchUntilIdle();
                    if (result.claimed() == 0) {
                        Thread.sleep(idlePollInterval.toMillis());
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException failure) {
                    LOGGER.error("Falló un ciclo del trabajador persistente SOS. Se reintentará desde el outbox. Tipo={}",
                            failure.getClass().getSimpleName());
                    pauseAfterFailure();
                }
            }
        } finally {
            running = false;
        }
    }

    @Override
    public void stop() {
        Thread activeThread = workerThread;
        running = false;
        if (activeThread == null || activeThread == Thread.currentThread()) {
            return;
        }
        activeThread.interrupt();
        try {
            activeThread.join(SHUTDOWN_WAIT.toMillis());
            if (activeThread.isAlive()) {
                LOGGER.warn("El worker SOS no alcanzó a detenerse dentro de {} ms; las entregas conservan sus leases.",
                        SHUTDOWN_WAIT.toMillis());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void stop(Runnable callback) {
        try {
            stop();
        } finally {
            callback.run();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }

    private void pauseAfterFailure() {
        try {
            Thread.sleep(idlePollInterval.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
