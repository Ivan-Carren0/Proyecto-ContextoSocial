package cl.entrenos.account.security;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;

public class AccountTypeAuthenticationProvider implements AuthenticationProvider {

    private final AuthenticationProvider delegate;

    public AccountTypeAuthenticationProvider(AuthenticationProvider delegate) {
        this.delegate = delegate;
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        Authentication authenticated = delegate.authenticate(authentication);
        if (!(authentication.getDetails() instanceof LoginAccountTypeDetails details)
                || hasAuthority(authenticated, "ROLE_ADMIN")) {
            return authenticated;
        }
        if (!hasAuthority(authenticated, "ROLE_" + details.getAccountType())) {
            throw new BadCredentialsException("Credenciales no válidas.");
        }
        return authenticated;
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return delegate.supports(authentication);
    }

    private static boolean hasAuthority(Authentication authentication, String expectedAuthority) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(expectedAuthority::equals);
    }
}
