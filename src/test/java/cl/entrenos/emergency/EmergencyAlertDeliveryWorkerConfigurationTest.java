package cl.entrenos.emergency;

import cl.entrenos.emergency.service.EmergencyAlertDeliveryBatchProcessor;
import cl.entrenos.emergency.worker.EmergencyAlertDeliveryWorker;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmergencyAlertDeliveryWorkerConfigurationTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(WorkerConfiguration.class)
            .withBean("conversionService", ConversionService.class,
                    ApplicationConversionService::getSharedInstance)
            .withBean(EmergencyAlertDeliveryBatchProcessor.class,
                    EmergencyAlertDeliveryWorkerConfigurationTest::idleProcessor);

    @Test
    void workerIsAbsentFromWebProcessByDefault() {
        contextRunner.run(context -> assertThat(context)
                .doesNotHaveBean(EmergencyAlertDeliveryWorker.class));
    }

    @Test
    void workerCanBeEnabledForItsDedicatedContainer() {
        contextRunner.withPropertyValues("entrenos.jobs.emergency-alert-worker.enabled=true")
                .run(context -> assertThat(context)
                        .hasSingleBean(EmergencyAlertDeliveryWorker.class));
    }

    @Test
    void workerKeepsPollingAndStopsWhenInterrupted() throws InterruptedException {
        EmergencyAlertDeliveryBatchProcessor processor = mock(EmergencyAlertDeliveryBatchProcessor.class);
        when(processor.dispatchUntilIdle()).thenReturn(
                new EmergencyAlertDeliveryBatchProcessor.DrainResult(1, 0, 0, 0, 0));
        EmergencyAlertDeliveryWorker worker = new EmergencyAlertDeliveryWorker(processor, Duration.ofMillis(5));

        worker.start();
        try {
            verify(processor, timeout(1000).atLeast(2)).dispatchUntilIdle();
        } finally {
            worker.stop();
        }

        assertThat(worker.isRunning()).isFalse();
    }

    private static EmergencyAlertDeliveryBatchProcessor idleProcessor() {
        EmergencyAlertDeliveryBatchProcessor processor = mock(EmergencyAlertDeliveryBatchProcessor.class);
        when(processor.dispatchUntilIdle()).thenReturn(
                new EmergencyAlertDeliveryBatchProcessor.DrainResult(1, 0, 0, 0, 0));
        return processor;
    }

    @Configuration(proxyBeanMethods = false)
    @Import(EmergencyAlertDeliveryWorker.class)
    static class WorkerConfiguration {
    }
}
