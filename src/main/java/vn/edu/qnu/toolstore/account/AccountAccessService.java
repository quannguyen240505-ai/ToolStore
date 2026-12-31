package vn.edu.qnu.toolstore.account;

import jakarta.servlet.http.HttpSession;
import java.util.Arrays;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
public class AccountAccessService {

    private final AccountProfileRepository profiles;
    private final UserAccountManagement users;

    AccountAccessService(AccountProfileRepository profiles, UserAccountManagement users) {
        this.profiles = profiles;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public AccountContext requireAuthenticatedAccount() {
        var session = currentSession();
        var principal = currentPrincipal(session);
        var profile = profiles.findById(principal.id()).orElse(null);
        var account = users.get(principal.id()).orElse(null);
        if (profile == null || account == null || !account.isEnabled()
                || profile.securityVersion() != principal.securityVersion()
                || AccountRoles.businessRole(account).filter(principal.role()::equals).isEmpty()) {
            invalidate(session);
            throw new InvalidAccountSession();
        }
        return new AccountContext(principal.id(), profile.fullName(), principal.role(), profile.securityVersion(),
                profile.mustChangePassword(), sessionId(session));
    }

    @Transactional(readOnly = true)
    public AccountContext requireCurrentAccount() {
        var context = requireAuthenticatedAccount();
        if (context.mustChangePassword()) {
            throw new AccessDeniedException("Password change required");
        }
        return context;
    }

    @Transactional(readOnly = true)
    public AccountContext requireRole(Role... roles) {
        var context = requireCurrentAccount();
        if (Arrays.stream(roles).noneMatch(required -> AccountRoles.allows(context.role(), required))) {
            throw new AccessDeniedException("Account lacks the required role");
        }
        return context;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recheckForWrite(AccountContext ctx) {
        if (ctx == null || ctx.mustChangePassword()) {
            throw new AccessDeniedException("Account context cannot authorize a write");
        }

        if (ctx.sessionId() == null) {
            if (!AccountRoles.STAFF.equals(ctx.role())) {
                throw new AccessDeniedException("Accepted checkout requires STAFF");
            }
            ctx.refreshFullName(lockAndVerify(ctx).fullName());
            return;
        }

        requireMatchingSession(ctx);
        var profile = lockAndVerify(ctx);
        requireMatchingSession(ctx);
        if (profile.mustChangePassword()) {
            throw new AccessDeniedException("Password change required");
        }
    }

    AccountProfile lockForPasswordChange(AccountContext ctx) {
        requireMatchingSession(ctx);
        var profile = lockAndVerify(ctx);
        requireMatchingSession(ctx);
        return profile;
    }

    private AccountProfile lockAndVerify(AccountContext ctx) {
        var profile = profiles.lockById(ctx.id()).orElse(null);
        var account = users.get(ctx.id()).orElse(null);
        if (profile == null || account == null || !account.isEnabled()
                || profile.securityVersion() != ctx.securityVersion()
                || AccountRoles.businessRole(account).filter(ctx.role()::equals).isEmpty()) {
            if (ctx.sessionId() != null) {
                invalidate(currentSession());
                throw new InvalidAccountSession();
            }
            throw new AccessDeniedException("Accepted checkout account is no longer valid");
        }
        if (ctx.sessionId() == null && profile.mustChangePassword()) {
            throw new AccessDeniedException("Accepted checkout requires a current password");
        }
        return profile;
    }

    private void requireMatchingSession(AccountContext ctx) {
        var session = currentSession();
        var principal = currentPrincipal(session);
        if (!sessionId(session).equals(ctx.sessionId()) || !principal.id().equals(ctx.id())
                || principal.securityVersion() != ctx.securityVersion() || !principal.role().equals(ctx.role())) {
            throw new AccessDeniedException("Account context does not match the current session");
        }
    }

    private static AccountPrincipal currentPrincipal(HttpSession session) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (session == null || authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountPrincipal principal)
                || !SessionLifecycleService.isAuthenticatedSession(session)) {
            throw new InvalidAccountSession();
        }
        return principal;
    }

    private static HttpSession currentSession() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest().getSession(false) : null;
    }

    private static String sessionId(HttpSession session) {
        try {
            return session.getId();
        } catch (IllegalStateException ex) {
            throw new InvalidAccountSession();
        }
    }

    private static void invalidate(HttpSession session) {
        if (session != null) {
            try {
                session.invalidate();
            } catch (IllegalStateException ex) {
                // The container or another request already ended the session.
            }
        }
        SecurityContextHolder.clearContext();
    }
}
