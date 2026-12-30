package cl.entrenos.account;

import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAlreadyRegisteredException;
import cl.entrenos.account.service.PersonRegistrationService;
import cl.entrenos.account.web.RegistrationForm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class PersonRegistrationConcurrencyTest {

    @Autowired
    private PersonRegistrationService registrationService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void clearRegistrationData() {
        jdbcTemplate.update("delete from admin_account_review");
        jdbcTemplate.update("delete from account_token");
        jdbcTemplate.update("delete from person_profile_interest");
        jdbcTemplate.update("delete from person_profile");
        jdbcTemplate.update("delete from account");
    }

    @Test
    void simultaneousRegistrationsForSameNormalizedEmailCreateOnlyOneAccount() throws Exception {
        String email = "concurrent-" + UUID.randomUUID() + "@ejemplo.cl";
        CountDownLatch bothPassedDuplicateCheck = new CountDownLatch(2);
        CountDownLatch allowPasswordEncodingToFinish = new CountDownLatch(1);
        when(passwordEncoder.encode(anyString())).thenAnswer(invocation -> {
            bothPassedDuplicateCheck.countDown();
            if (!allowPasswordEncodingToFinish.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("La prueba no liberó ambas transacciones a tiempo.");
            }
            return "hash-de-prueba";
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> registerOnce(email));
            Future<Boolean> second = executor.submit(() -> registerOnce(email));
            assertThat(bothPassedDuplicateCheck.await(10, TimeUnit.SECONDS)).isTrue();
            allowPasswordEncodingToFinish.countDown();

            List<Boolean> outcomes = List.of(
                    first.get(15, TimeUnit.SECONDS),
                    second.get(15, TimeUnit.SECONDS));

            assertThat(outcomes).containsExactlyInAnyOrder(true, false);
            assertThat(accountRepository.findByEmailNormalized(email)).isPresent();
            assertThat(accountRepository.count()).isEqualTo(1);
        } finally {
            allowPasswordEncodingToFinish.countDown();
            executor.shutdownNow();
        }
    }

    private boolean registerOnce(String email) {
        try {
            registrationService.register(form(email));
            return true;
        } catch (EmailAlreadyRegisteredException exception) {
            return false;
        }
    }

    private static RegistrationForm form(String email) {
        RegistrationForm form = new RegistrationForm();
        form.setDisplayName("Persona de prueba");
        form.setEmail(email);
        form.setPassword("clave-segura-de-prueba");
        form.setBirthYear(1958);
        form.setInterests(Set.of("Caminatas", "Lectura"));
        return form;
    }
}
