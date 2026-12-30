package cl.entrenos.account.security;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.AccountStatus;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class AccountUserDetailsService implements UserDetailsService {

    private final AccountRepository accountRepository;

    public AccountUserDetailsService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        String normalizedEmail = EmailAddressNormalizer.normalize(username);
        Account account = accountRepository.findByEmailNormalized(normalizedEmail)
                .filter(candidate -> candidate.getStatus() == AccountStatus.ACTIVE)
                .filter(candidate -> candidate.isEmailVerified() && candidate.isAdminApproved())
                .orElseThrow(() -> new UsernameNotFoundException("Cuenta activa no disponible."));
        return User.withUsername(account.getEmailNormalized())
                .password(account.getPasswordHash())
                .roles(account.getAccountType().name())
                .build();
    }
}
