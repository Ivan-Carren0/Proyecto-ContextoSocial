package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountToken;
import cl.entrenos.account.domain.TokenPurpose;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AccountTokenRepository;
import cl.entrenos.account.security.AuthRateLimitService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

@Service
public class PasswordResetService {

    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 64;

    private final AccountRepository accountRepository;
    private final AccountTokenRepository tokenRepository;
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetEmailSender emailSender;
    private final VerificationTokenGenerator tokenGenerator;
    private final AuthRateLimitService rateLimitService;
    private final Clock clock;
    private final Duration tokenTtl;

    public PasswordResetService(AccountRepository accountRepository,
                                AccountTokenRepository tokenRepository,
                                JdbcTemplate jdbcTemplate,
                                PasswordEncoder passwordEncoder,
                                PasswordResetEmailSender emailSender,
                                VerificationTokenGenerator tokenGenerator,
                                AuthRateLimitService rateLimitService,
                                Clock clock,
                                @Value("${entrenos.access.password-reset-token-ttl:PT30M}") Duration tokenTtl) {
        this.accountRepository = accountRepository;
        this.tokenRepository = tokenRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.emailSender = emailSender;
        this.tokenGenerator = tokenGenerator;
        this.rateLimitService = rateLimitService;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
    }

    @Transactional
    public void requestReset(String email, String clientAddress) {
        if (!rateLimitService.allowPasswordResetRequest(email, clientAddress)) {
            return;
        }
        String normalizedEmail = EmailAddressNormalizer.normalize(email);
        if (normalizedEmail.isBlank() || normalizedEmail.length() > 254) {
            return;
        }
        Account account = accountRepository.findByEmailNormalized(normalizedEmail)
                .map(candidate -> accountRepository.findByIdForUpdate(candidate.getId()).orElse(null))
                .orElse(null);
        if (!isEligible(account)) {
            return;
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        tokenRepository.findUnusedByAccountIdAndPurposeForUpdate(account.getId(), TokenPurpose.PASSWORD_RESET)
                .forEach(token -> token.expireAt(now));

        String rawToken = tokenGenerator.generate();
        tokenRepository.save(new AccountToken(account, TokenPurpose.PASSWORD_RESET,
                TokenHasher.sha256(rawToken), now, now.plus(tokenTtl)));
        emailSender.send(account.getEmailNormalized(), rawToken);
    }

    @Transactional(readOnly = true)
    public boolean isUsable(String rawToken) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 128) {
            return false;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        return tokenRepository.findByTokenHashAndPurpose(TokenHasher.sha256(rawToken), TokenPurpose.PASSWORD_RESET)
                .filter(token -> token.isUsableAt(now))
                .filter(token -> isEligible(token.getAccount()))
                .isPresent();
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        validatePassword(newPassword);
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 128) {
            throw new InvalidPasswordResetTokenException();
        }
        String tokenHash = TokenHasher.sha256(rawToken);
        java.util.UUID accountId = tokenRepository.findAccountIdByTokenHashAndPurpose(tokenHash, TokenPurpose.PASSWORD_RESET)
                .orElseThrow(InvalidPasswordResetTokenException::new);
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(InvalidPasswordResetTokenException::new);
        AccountToken token = tokenRepository.findByTokenHashAndPurposeForUpdate(tokenHash, TokenPurpose.PASSWORD_RESET)
                .orElseThrow(InvalidPasswordResetTokenException::new);
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (!token.isUsableAt(now) || !isEligible(account)) {
            throw new InvalidPasswordResetTokenException();
        }
        account.replacePasswordHash(passwordEncoder.encode(newPassword));
        token.markUsedAt(now);
        jdbcTemplate.update("DELETE FROM account_session WHERE account_id = ?", account.getId());
    }

    private static boolean isEligible(Account account) {
        return account != null && account.getStatus() == AccountStatus.ACTIVE
                && account.isEmailVerified() && account.isAdminApproved();
    }

    private static void validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("La contraseña debe tener entre 8 y 64 caracteres.");
        }
        if (RegistrationPasswordPolicy.exceedsBcryptByteLimit(password)) {
            throw new IllegalArgumentException(RegistrationPasswordPolicy.BYTE_LENGTH_ERROR);
        }
    }
}
