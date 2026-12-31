package vn.edu.qnu.toolstore.account;

import java.util.Objects;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

public final class AccountContext {

    private final UserAccountIdentifier id;
    private String fullName;
    private final Role role;
    private final long securityVersion;
    private final boolean mustChangePassword;
    private final String sessionId;

    /**
     * Context for the server-side T2 handoff from a persisted PROCESSING attempt.
     * The caller supplies the accepted owner and version and rechecks the attempt under its locks.
     */
    public AccountContext(UserAccountIdentifier id, String fullName, Role role, long securityVersion,
            boolean mustChangePassword) {
        this(id, fullName, role, securityVersion, mustChangePassword, null);
    }

    AccountContext(UserAccountIdentifier id, String fullName, Role role, long securityVersion,
            boolean mustChangePassword, String sessionId) {
        this.id = Objects.requireNonNull(id);
        this.fullName = fullName;
        this.role = Objects.requireNonNull(role);
        this.securityVersion = securityVersion;
        this.mustChangePassword = mustChangePassword;
        this.sessionId = sessionId;
    }

    public UserAccountIdentifier id() {
        return id;
    }

    public String fullName() {
        return fullName;
    }

    public Role role() {
        return role;
    }

    public long securityVersion() {
        return securityVersion;
    }

    public boolean mustChangePassword() {
        return mustChangePassword;
    }

    String sessionId() {
        return sessionId;
    }

    void refreshFullName(String fullName) {
        this.fullName = fullName;
    }
}
