package cl.entrenos;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.OK;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class VercelContainerHttpSmokeTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void loginPageRespondsOverTheEmbeddedHttpServer() {
        ResponseEntity<String> response = restTemplate.getForEntity("/login", String.class);

        assertThat(response.getStatusCode()).isEqualTo(OK);
        assertThat(response.getBody()).isNotBlank();
        assertThat(response.getBody()).contains("name=\"username\"");
    }
}
