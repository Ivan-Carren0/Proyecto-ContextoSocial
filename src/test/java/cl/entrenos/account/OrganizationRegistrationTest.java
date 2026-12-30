package cl.entrenos.account;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.security.AccountUserDetailsService;
import cl.entrenos.activity.domain.OrganizationProfile;
import cl.entrenos.activity.domain.OrganizationVerificationState;
import cl.entrenos.activity.persistence.OrganizationProfileRepository;
import cl.entrenos.activity.persistence.OrganizationSubmissionRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrganizationRegistrationTest {

    private static final String EMAIL = "rf04@ejemplo.cl";
    private static final String SECOND_EMAIL = "rf04-second@ejemplo.cl";
    private static final String PASSWORD = "PruebaSegura123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private OrganizationProfileRepository profileRepository;

    @Autowired
    private OrganizationSubmissionRepository submissionRepository;

    @Autowired
    private AccountUserDetailsService userDetailsService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private JavaMailSender mailSender;

    @AfterEach
    void cleanDatabase() {

        jdbcTemplate.update(
                "DELETE FROM account WHERE email_normalized IN (?, ?)",
                EMAIL,
                SECOND_EMAIL
        );
    }

    @Test
    void shouldShowRegistrationForm() throws Exception {

        mockMvc.perform(get("/registro/organizacion"))
                .andExpect(status().isOk())
                .andExpect(view().name("registration/organization-form"));
    }

    @Test
    void shouldRegisterPendingOrganization() throws Exception {

        mockMvc.perform(registration(EMAIL, "12.345.678-5", "Salud"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/registro/organizacion/pendiente"));

        Account account = accountRepository
                .findByEmailNormalized(EMAIL)
                .orElseThrow();

        assertThat(account.getAccountType())
                .isEqualTo(AccountType.ORGANIZATION);

        assertThat(account.getStatus())
                .isEqualTo(AccountStatus.PENDING_REVIEW);

        assertThat(account.isAdminApproved()).isFalse();

        assertThat(account.getPasswordHash()).isNotEqualTo(PASSWORD);

        assertThat(passwordEncoder.matches(
                PASSWORD, account.getPasswordHash()
        )).isTrue();

        OrganizationProfile profile = profileRepository
                .findById(account.getId())
                .orElseThrow();

        assertThat(profile.getRutNormalized())
                .isEqualTo("12345678-5");

        assertThat(profile.getVerificationState())
                .isEqualTo(OrganizationVerificationState.PENDING);

        assertThat(submissionRepository.findAll())
                .filteredOn(submission ->
                        submission.getOrganizationId().equals(account.getId()))
                .singleElement()
                .satisfies(submission ->
                        assertThat(submission.getSubmittedFields())
                                .doesNotContain(PASSWORD));

        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void shouldRejectInvalidRut() throws Exception {

        mockMvc.perform(registration(EMAIL, "12345678-6", "Salud"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "rut"));

        assertThat(accountRepository.existsByEmailNormalized(EMAIL))
                .isFalse();
    }

    @Test
    void shouldRejectDuplicateEmail() throws Exception {

        mockMvc.perform(registration(EMAIL, "12345678-5", "Salud"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(registration(EMAIL.toUpperCase(), "6000000-K", "Salud"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "email"));
    }

    @Test
    void shouldRejectDuplicateRut() throws Exception {

        mockMvc.perform(registration(EMAIL, "12.345.678-5", "Salud"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(registration(SECOND_EMAIL, "12345678-5", "Salud"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "rut"));

        assertThat(accountRepository.existsByEmailNormalized(SECOND_EMAIL))
                .isFalse();
    }

    @Test
    void shouldRejectInvalidOrganizationType() throws Exception {

        mockMvc.perform(registration(EMAIL, "12345678-5", "Tipo inexistente"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "orgType"));

        assertThat(accountRepository.existsByEmailNormalized(EMAIL))
                .isFalse();
    }

    @Test
    void pendingOrganizationCannotAuthenticate() throws Exception {

        mockMvc.perform(registration(EMAIL, "12345678-5", "Salud"))
                .andExpect(status().is3xxRedirection());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername(EMAIL))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void shouldShowPendingRegistrationPage() throws Exception {

        mockMvc.perform(get("/registro/organizacion/pendiente"))
                .andExpect(status().isOk())
                .andExpect(view().name("registration/organization-pending"));
    }

    private MockHttpServletRequestBuilder registration(
            String email, String rut, String orgType) {

        return post("/registro/organizacion")
                .with(csrf())
                .param("legalName", "Organización de prueba")
                .param("rut", rut)
                .param("email", email)
                .param("password", PASSWORD)
                .param("orgType", orgType)
                .param("responsibleName", "Responsable de prueba");
    }
}