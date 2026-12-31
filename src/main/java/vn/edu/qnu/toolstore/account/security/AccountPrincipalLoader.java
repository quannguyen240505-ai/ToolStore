package vn.edu.qnu.toolstore.account.security;

import java.util.Locale;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;

@Service
@Primary
class AccountPrincipalLoader implements UserDetailsService {

    private final UserDetailsService delegate;
    private final UserAccountManagement users;
    private final AccountProfileRepository profiles;

    AccountPrincipalLoader(@Qualifier("springSecurityAuthenticationManagement") UserDetailsService delegate,
            UserAccountManagement users,
            AccountProfileRepository profiles) {
        this.delegate = delegate;
        this.users = users;
        this.profiles = profiles;
    }

    @Override
    @Transactional
    public UserDetails loadUserByUsername(String raw) {
        if (raw == null || raw.isBlank()) {
            throw unavailableAccount();
        }
        var username = raw.strip().toLowerCase(Locale.ROOT);
        var id = users.findByUsername(username).orElseThrow(AccountPrincipalLoader::unavailableAccount).getId();
        var profile = profiles.lockById(id).orElseThrow(AccountPrincipalLoader::unavailableAccount);
        var account = users.get(id).orElseThrow(AccountPrincipalLoader::unavailableAccount);
        // The database collation can also match names that differ by accents.
        if (!username.equals(account.getUsername().toLowerCase(Locale.ROOT))) {
            throw unavailableAccount();
        }
        var role = AccountRoles.businessRole(account).orElseThrow(AccountPrincipalLoader::unavailableAccount);
        return new AccountPrincipal(id, role, profile.securityVersion(), delegate.loadUserByUsername(username));
    }

    private static UsernameNotFoundException unavailableAccount() {
        return new UsernameNotFoundException("Account unavailable");
    }
}
