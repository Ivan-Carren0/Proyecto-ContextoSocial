package cl.entrenos.moderation.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.trust.domain.AccountBlock;
import cl.entrenos.trust.persistence.AccountBlockRepository;
import cl.entrenos.trust.service.TrustAccessPolicy;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountBlockService {

    private final AccountRepository accountRepository;
    private final AccountBlockRepository blockRepository;
    private final TrustAccessPolicy policy;
    private final Clock clock;

    public AccountBlockService(AccountRepository accountRepository,
                               AccountBlockRepository blockRepository,
                               TrustAccessPolicy policy, Clock clock) {
        this.accountRepository = accountRepository;
        this.blockRepository = blockRepository;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<BlockView> list(String authenticatedEmail) {
        Account owner = requireEligiblePerson(authenticatedEmail);
        return blockRepository.findByBlocker_IdOrderByCreatedAtDesc(owner.getId()).stream()
                .filter(AccountBlock::isActive)
                .map(block -> new BlockView(block.getBlocked().getId(),
                        displayName(block.getBlocked()), block.getCreatedAt()))
                .toList();
    }

    @Transactional
    public BlockView block(String authenticatedEmail, UUID targetId) {
        if (targetId == null) throw badRequest("Indica una cuenta para bloquear.");
        Account initial = requireEligiblePerson(authenticatedEmail);
        if (initial.getId().equals(targetId)) throw badRequest("No puedes bloquear tu propia cuenta.");
        LockedPair pair = lockPair(initial.getId(), targetId);
        if (!policy.isEligiblePerson(pair.owner()) || !policy.isEligiblePerson(pair.target())) {
            throw forbidden("Solo puedes bloquear a otra persona con cuenta elegible.");
        }

        AccountBlock block = blockRepository.findPairForUpdate(pair.owner().getId(), pair.target().getId())
                .orElseGet(() -> AccountBlock.block(pair.owner(), pair.target(), now()));
        if (!block.isActive()) block.reactivate(now());
        block = blockRepository.saveAndFlush(block);
        return new BlockView(pair.target().getId(), displayName(pair.target()), block.getCreatedAt());
    }

    @Transactional
    public void unblock(String authenticatedEmail, UUID targetId) {
        if (targetId == null) throw badRequest("Indica una cuenta para desbloquear.");
        Account initial = requireEligiblePerson(authenticatedEmail);
        if (initial.getId().equals(targetId)) throw badRequest("No puedes desbloquear tu propia cuenta.");
        LockedPair pair = lockPair(initial.getId(), targetId);
        if (!policy.isEligiblePerson(pair.owner())) {
            throw forbidden("La cuenta no puede administrar bloqueos.");
        }
        blockRepository.findPairForUpdate(pair.owner().getId(), pair.target().getId())
                .ifPresent(block -> {
                    if (block.isActive()) {
                        block.unblock(now());
                        blockRepository.saveAndFlush(block);
                    }
                });
    }

    private LockedPair lockPair(UUID ownerId, UUID targetId) {
        List<UUID> ids = List.of(ownerId, targetId).stream().sorted(Comparator.naturalOrder()).toList();
        Account first = accountRepository.findByIdForUpdate(ids.getFirst())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "La cuenta no está disponible."));
        Account second = accountRepository.findByIdForUpdate(ids.getLast())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "La cuenta no está disponible."));
        return new LockedPair(ownerId.equals(first.getId()) ? first : second,
                targetId.equals(first.getId()) ? first : second);
    }

    private Account requireEligiblePerson(String email) {
        if (email == null || email.isBlank()) throw forbidden("Se requiere una cuenta personal elegible.");
        return accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(email))
                .filter(policy::isEligiblePerson)
                .orElseThrow(() -> forbidden("Se requiere una cuenta personal elegible."));
    }

    private static String displayName(Account account) {
        PersonProfile profile = account.getPersonProfile();
        return profile == null ? "Persona" : profile.getDisplayName();
    }

    private OffsetDateTime now() { return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC); }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static AccessDeniedException forbidden(String message) { return new AccessDeniedException(message); }

    public record BlockView(UUID accountId, String displayName, OffsetDateTime createdAt) { }

    private record LockedPair(Account owner, Account target) { }
}
