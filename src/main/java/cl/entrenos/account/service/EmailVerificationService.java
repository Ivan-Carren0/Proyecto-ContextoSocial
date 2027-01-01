package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountToken;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.TokenPurpose;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AccountTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Clock;
import java.time.OffsetDateTime;

@Service
public class EmailVerificationService {

    private final AccountTokenRepository tokenRepository;
    private final AccountRepository accountRepository;
    private final RegistrationEmailSender emailSender;
    private final VerificationTokenGenerator tokenGenerator;
    private final Clock clock;
    private final Duration tokenTtl;
    private final Duration resendCooldown;

    public EmailVerificationService(AccountTokenRepository tokenRepository,
                                    AccountRepository accountRepository,
                                    RegistrationEmailSender emailSender,
                                    VerificationTokenGenerator tokenGenerator,
                                    Clock clock,
                                    @Value("${entrenos.registration.verification-token-ttl:PT24H}") Duration tokenTtl,
                                    @Value("${entrenos.registration.verification-resend-cooldown:PT1M}") Duration resendCooldown) {
        this.tokenRepository = tokenRepository;
        this.accountRepository = accountRepository;
        this.emailSender = emailSender;
        this.tokenGenerator = tokenGenerator;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
        this.resendCooldown = resendCooldown;
    }

    @Transactional
    public void verify(String rawToken) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 128) {
            throw new InvalidVerificationTokenException();
        }
        AccountToken tokenReference = tokenRepository
                .findByTokenHashAndPurpose(TokenHasher.sha256(rawToken), TokenPurpose.EMAIL_VERIFICATION)
                .orElseThrow(InvalidVerificationTokenException::new);
        OffsetDateTime now = OffsetDateTime.now(clock);
        Account account = accountRepository.findByIdForUpdate(tokenReference.getAccount().getId())
                .orElseThrow(InvalidVerificationTokenException::new);
        AccountToken token = tokenRepository
                .findByTokenHashAndPurposeForUpdate(TokenHasher.sha256(rawToken), TokenPurpose.EMAIL_VERIFICATION)
                .orElseThrow(InvalidVerificationTokenException::new);
        if (!token.isUsableAt(now)) {
            throw new InvalidVerificationTokenException();
        }
        if (account.getStatus() != AccountStatus.PENDING_REVIEW) {
            throw new InvalidVerificationTokenException();
        }
        token.markUsedAt(now);
        account.markEmailVerified(now);
    }

    @Transactional(readOnly = true)
    public boolean isUsable(String rawToken) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 128) {
            return false;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        return tokenRepository.findByTokenHashAndPurpose(TokenHasher.sha256(rawToken), TokenPurpose.EMAIL_VERIFICATION)
                .filter(token -> token.isUsableAt(now))
                .filter(token -> token.getAccount().getStatus() == AccountStatus.PENDING_REVIEW)
                .isPresent();
    }

    @Transactional
    public void requestResend(String email) {
        String normalizedEmail = EmailAddressNormalizer.normalize(email);
        if (normalizedEmail.isBlank()) {
            return;
        }
        Account account = accountRepository.findByEmailNormalized(normalizedEmail)
                .map(candidate -> accountRepository.findByIdForUpdate(candidate.getId()).orElse(null))
                .orElse(null);
        if (account == null || account.getAccountType() != AccountType.PERSON
                || account.getStatus() != AccountStatus.PENDING_REVIEW
                || account.isEmailVerified()) {
            return;
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        AccountToken latest = tokenRepository
                .findTopByAccount_IdAndPurposeOrderByCreatedAtDesc(account.getId(), TokenPurpose.EMAIL_VERIFICATION)
                .orElse(null);
        if (latest != null && latest.getCreatedAt().plus(resendCooldown).isAfter(now)) {
            return;
        }
        tokenRepository.findUnusedByAccountIdAndPurposeForUpdate(account.getId(), TokenPurpose.EMAIL_VERIFICATION)
                .forEach(token -> token.markUsedAt(now));

        String rawToken = tokenGenerator.generate();
        AccountToken token = new AccountToken(account, TokenPurpose.EMAIL_VERIFICATION,
                TokenHasher.sha256(rawToken), now, now.plus(tokenTtl));
        tokenRepository.save(token);
        emailSender.sendVerification(account.getEmailNormalized(), rawToken);
    }
}
