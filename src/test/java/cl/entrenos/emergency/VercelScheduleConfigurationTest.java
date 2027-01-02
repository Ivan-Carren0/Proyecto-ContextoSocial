package cl.entrenos.emergency;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class VercelScheduleConfigurationTest {
    private static final String JOB_PATH = "/internal/jobs/activity-cancellation-notices";

    @Test
    void staticScheduleUsesSupportedHobbyCadenceAndTheProtectedPostRoute() throws IOException {
        JsonNode root = new ObjectMapper().readTree(Files.readString(Path.of("vercel.json")));
        JsonNode schedules = root.path("schedules");

        assertThat(root.path("framework").asText()).isEqualTo("container");
        assertThat(root.has("crons")).isFalse();
        assertThat(schedules.size()).isEqualTo(1);
        JsonNode job = schedules.path("rf16-activity-cancellation-notices");
        assertThat(fieldNames(job)).containsExactlyInAnyOrder("schedule", "path", "requestMethod");
        assertThat(job.path("schedule").asText()).isEqualTo("*/15 * * * *");
        assertThat(job.path("path").asText()).isEqualTo(JOB_PATH);
        assertThat(job.path("requestMethod").asText()).isEqualTo("POST");
    }

    @Test
    void sosDaemonUsesDedicatedWorkerImageInSouthAmericaAtMinimumMemory() throws IOException {
        JsonNode root = new ObjectMapper().readTree(Files.readString(Path.of("vercel.json")));
        JsonNode daemons = root.path("daemons");
        JsonNode worker = daemons.path("emergency-alert-worker");

        assertThat(daemons.size()).isEqualTo(1);
        assertThat(fieldNames(worker)).containsExactlyInAnyOrder(
                "root", "entrypoint", "instances", "resources", "terminationGracePeriodSeconds");
        assertThat(worker.path("root").asText()).isEqualTo(".");
        assertThat(worker.path("entrypoint").asText()).isEqualTo("Dockerfile.emergency-worker");
        assertThat(worker.path("instances").size()).isEqualTo(1);
        assertThat(worker.path("instances").path("gru1").asInt()).isEqualTo(1);
        assertThat(worker.path("resources").path("requests").path("memory").asText()).isEqualTo("1Gi");
        assertThat(worker.path("terminationGracePeriodSeconds").asInt()).isEqualTo(30);

        String workerDockerfile = Files.readString(Path.of("Dockerfile.emergency-worker"));
        String webDockerfile = Files.readString(Path.of("Dockerfile.vercel"));
        assertThat(workerDockerfile).contains("ENTRENOS_EMERGENCY_ALERT_WORKER_ENABLED=true");
        assertThat(webDockerfile).doesNotContain("ENTRENOS_EMERGENCY_ALERT_WORKER_ENABLED=true");
    }

    private Set<String> fieldNames(JsonNode node) {
        Set<String> fields = new HashSet<>();
        node.fieldNames().forEachRemaining(fields::add);
        return fields;
    }
}
