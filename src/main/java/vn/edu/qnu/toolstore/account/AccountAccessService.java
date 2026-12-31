package vn.edu.qnu.toolstore.account;

import java.util.Arrays;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.service.AccountSessionChecks;

@Service
public class AccountAccessService {

    private final AccountSessionChecks checks;

    AccountAccessService(AccountSessionChecks checks) {
        this.checks = checks;
    }

    @Transactional(readOnly = true)
    public AccountContext requireAuthenticatedAccount() {
        var account = checks.requireAuthenticatedAccount();
        var session = account.session();
        return new AccountContext(session.accountId(), account.fullName(), session.role(), session.securityVersion(),
                account.mustChangePassword(), account.sessionId());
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
            ctx.refreshFullName(checks.recheckAcceptedCheckout(ctx.id(), ctx.role(), ctx.securityVersion()));
            return;
        }

        checks.recheckSessionForWrite(ctx.id(), ctx.role(), ctx.securityVersion(), ctx.sessionId());
    }
}
