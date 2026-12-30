package cl.entrenos.account.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.domain.AccountType;
import cl.entrenos.account.domain.AdminAccountReview;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.persistence.AdminAccountReviewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class AdminReviewService {

    private final AccountRepository accountRepository;
    private final AdminAccountReviewRepository reviewRepository;
    private final Clock clock;

    public AdminReviewService(AccountRepository accountRepository,
                              AdminAccountReviewRepository reviewRepository, Clock clock) {
        this.accountRepository = accountRepository;
        this.reviewRepository = reviewRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Account> findPendingPeopleForReview() {
        return accountRepository.findByAccountTypeAndStatusAndAdminApprovedFalseOrderByCreatedAtAsc(
                AccountType.PERSON, AccountStatus.PENDING_REVIEW);
    }

    @Transactional
    public void reviewPerson(UUID accountId, String adminEmail, ReviewDecision decision, String reason) {
        if (decision == null || reason == null || reason.isBlank() || reason.strip().length() > 500) {
            throw new IllegalArgumentException("La decisión y un motivo de hasta 500 caracteres son obligatorios.");
        }

        Account admin = accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(adminEmail))
                .filter(account -> account.getAccountType() == AccountType.ADMIN
                        && account.getStatus() == AccountStatus.ACTIVE && account.isEmailVerified())
                .orElseThrow(() -> new IllegalStateException("Se requiere una cuenta ADMIN activa."));
        Account person = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new IllegalArgumentException("La cuenta solicitada no existe."));
        if (person.getAccountType() != AccountType.PERSON
                || person.getStatus() != AccountStatus.PENDING_REVIEW
                || person.isAdminApproved()) {
            throw new IllegalStateException("La cuenta no está pendiente de una decisión administrativa.");
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        person.applyAdminDecision(decision, now);
        reviewRepository.save(new AdminAccountReview(person, admin, decision, reason.strip(), now));
    }
}
