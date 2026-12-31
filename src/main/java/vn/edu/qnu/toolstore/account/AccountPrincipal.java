package vn.edu.qnu.toolstore.account;

import java.io.Serial;
import java.util.Collection;
import java.util.List;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

final class AccountPrincipal implements UserDetails, CredentialsContainer {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UserAccountIdentifier id;
    private final Role role;
    private final long securityVersion;
    private final String username;
    private final boolean enabled;
    private final List<GrantedAuthority> authorities;
    private transient String credential;

    AccountPrincipal(UserAccountIdentifier id, Role role, long securityVersion, UserDetails delegate) {
        this.id = id;
        this.role = role;
        this.securityVersion = securityVersion;
        this.username = delegate.getUsername();
        this.enabled = delegate.isEnabled();
        this.authorities = List.copyOf(delegate.getAuthorities());
        this.credential = delegate.getPassword();
    }

    UserAccountIdentifier id() {
        return id;
    }

    Role role() {
        return role;
    }

    long securityVersion() {
        return securityVersion;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public String getPassword() {
        return credential;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public void eraseCredentials() {
        credential = null;
    }
}
