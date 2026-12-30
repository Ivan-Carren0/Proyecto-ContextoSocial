package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.BootstrapLockRepository;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;

@Service
public class AdminBootstrapService {

    private static final String LOCK_KEY = "ADMIN_INITIAL";

    private final AccountRepository accountRepository;
    private final BootstrapLockRepository lockRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AdminBootstrapService(AccountRepository accountRepository,
                                 BootstrapLockRepository lockRepository,
                                 PasswordEncoder passwordEncoder, Clock clock) {
        this.accountRepository = accountRepository;
        this.lockRepository = lockRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public void bootstrap(String email, String password, boolean production) {
        lockRepository.findByLockKey(LOCK_KEY)
                .orElseThrow(() -> new IllegalStateException("Falta la fila de bloqueo del aprovisionamiento ADMIN."));

        if (accountRepository.countByAccountType(AccountType.ADMIN) > 0) {
            return;
        }

        boolean emailProvided = email != null && !email.isBlank();
        boolean passwordProvided = password != null && !password.isBlank();
        if (!emailProvided && !passwordProvided && !production) {
            return;
        }
        if (!emailProvided || !passwordProvided) {
            throw new IllegalStateException("ENTRENOS_ADMIN_EMAIL y ENTRENOS_ADMIN_PASSWORD son obligatorias para aprovisionar ADMIN.");
        }

        String normalizedEmail = EmailAddressNormalizer.normalize(email);
        if (normalizedEmail.length() > 254 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException("La configuración de ADMIN supera los límites de correo o contraseña.");
        }
        try {
            new InternetAddress(normalizedEmail, true).validate();
        } catch (AddressException exception) {
            throw new IllegalStateException("ENTRENOS_ADMIN_EMAIL debe contener un correo válido.");
        }
        if (accountRepository.existsByEmailNormalized(normalizedEmail)) {
            throw new IllegalStateException("El correo de aprovisionamiento ya pertenece a otra cuenta.");
        }
        Account initialAdmin = Account.initialAdmin(normalizedEmail, passwordEncoder.encode(password),
                OffsetDateTime.now(clock));
        accountRepository.saveAndFlush(initialAdmin);
    }
}
