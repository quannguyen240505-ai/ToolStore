package vn.edu.qnu.toolstore.account.service;

import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.account.security.AccountSession;
import vn.edu.qnu.toolstore.account.security.InvalidAccountSession;

/** Internal verification shared by the ACC integration service and the password service. */
@Service
public class AccountSessionChecks {

    private final AccountProfileRepository profiles;
    private final UserAccountManagement users;

    AccountSessionChecks(AccountProfileRepository profiles, UserAccountManagement users) {
        this.profiles = profiles;
        this.users = users;
    }

    public AuthenticatedAccount requireAuthenticatedAccount() {
        var session = AccountSession.requireCurrent();
        var profile = profiles.findById(session.accountId()).orElse(null);
        if (!matchesAccount(profile, session.accountId(), session.role(), session.securityVersion())) {
            session.invalidate();
            throw new InvalidAccountSession();
        }
        return new AuthenticatedAccount(session, profile.fullName(), profile.mustChangePassword(), session.id());
    }

    public void recheckSessionForWrite(UserAccountIdentifier id, Role role, long version, String sessionId) {
        var profile = lockForSession(id, role, version, sessionId);
        if (profile.mustChangePassword()) {
            throw new AccessDeniedException("Password change required");
        }
    }

    public String recheckAcceptedCheckout(UserAccountIdentifier id, Role role, long version) {
        var profile = profiles.lockById(id).orElse(null);
        if (!matchesAccount(profile, id, role, version)) {
            throw new AccessDeniedException("Accepted checkout account is no longer valid");
        }
        if (profile.mustChangePassword()) {
            throw new AccessDeniedException("Accepted checkout requires a current password");
        }
        return profile.fullName();
    }

    AccountProfile lockForPasswordChange(AuthenticatedAccount account) {
        var session = account.session();
        return lockForSession(session.accountId(), session.role(), session.securityVersion(), account.sessionId());
    }

    private AccountProfile lockForSession(UserAccountIdentifier id, Role role, long version, String sessionId) {
        var session = requireMatchingSession(id, role, version, sessionId);
        var profile = profiles.lockById(id).orElse(null);
        if (!matchesAccount(profile, id, role, version)) {
            session.invalidate();
            throw new InvalidAccountSession();
        }
        requireMatchingSession(id, role, version, sessionId);
        return profile;
    }

    private boolean matchesAccount(AccountProfile profile, UserAccountIdentifier id, Role role, long version) {
        var account = users.get(id).orElse(null);
        return profile != null && account != null && account.isEnabled() && profile.securityVersion() == version
                && AccountRoles.businessRole(account).filter(role::equals).isPresent();
    }

    private static AccountSession requireMatchingSession(UserAccountIdentifier id, Role role, long version,
            String sessionId) {
        var session = AccountSession.requireCurrent();
        if (!session.id().equals(sessionId) || !session.accountId().equals(id)
                || session.securityVersion() != version || !session.role().equals(role)) {
            throw new AccessDeniedException("Account context does not match the current session");
        }
        return session;
    }

    public record AuthenticatedAccount(AccountSession session, String fullName, boolean mustChangePassword,
            String sessionId) {
    }
}
