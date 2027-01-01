package vn.edu.qnu.toolstore.account.security;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import vn.edu.qnu.toolstore.account.SessionLifecycleService;

/** ACC's view of the authenticated HTTP session, without exposing credentials. */
public final class AccountSession {

    private static final String AUTHENTICATED_SESSION = SessionLifecycleService.class.getName();

    private final HttpSession session;
    private final AccountPrincipal principal;
    private final SessionBinding binding;

    private AccountSession(HttpSession session, AccountPrincipal principal, SessionBinding binding) {
        this.session = session;
        this.principal = principal;
        this.binding = binding;
    }

    public static boolean hasAccountPrincipal() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AccountPrincipal;
    }

    public static AccountSession requireCurrent() {
        var session = currentSession();
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        var binding = bindingOf(session);
        if (binding == null || authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AccountPrincipal principal)) {
            throw new InvalidAccountSession();
        }
        return new AccountSession(session, principal, binding);
    }

    public UserAccountIdentifier accountId() {
        return principal.id();
    }

    public Role role() {
        return principal.role();
    }

    public long securityVersion() {
        return principal.securityVersion();
    }

    public String id() {
        return sessionId(session);
    }

    public void invalidate() {
        synchronized (binding) {
            var authentication = storedAuthentication();
            // A request with the previous principal must not end the session being refreshed.
            if (authentication != null && authentication.getPrincipal() == principal
                    && binding.pendingRefresh != principal) {
                try {
                    session.invalidate();
                } catch (IllegalStateException ex) {
                    // The container or another request already ended the session.
                }
            }
        }
        SecurityContextHolder.clearContext();
    }

    public void refreshVersionAfterCommit(long version) {
        synchronized (binding) {
            var authentication = storedAuthentication();
            if (authentication == null || authentication.getPrincipal() != principal) {
                return;
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    refreshVersion(version);
                }

                @Override
                public void afterCompletion(int status) {
                    synchronized (binding) {
                        if (binding.pendingRefresh == principal) {
                            binding.pendingRefresh = null;
                        }
                    }
                }
            });
            binding.pendingRefresh = principal;
        }
    }

    private void refreshVersion(long version) {
        synchronized (binding) {
            var authentication = storedAuthentication();
            if (authentication == null || authentication.getPrincipal() != principal) {
                return;
            }
            var replacement = UsernamePasswordAuthenticationToken.authenticated(
                    principal.withSecurityVersion(version), null, authentication.getAuthorities());
            replacement.setDetails(authentication.getDetails());
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(replacement);
            try {
                session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
                SecurityContextHolder.setContext(context);
            } catch (IllegalStateException ex) {
                // Logout or expiration during the password change must not recreate the session.
            }
        }
    }

    private Authentication storedAuthentication() {
        return storedAuthentication(session);
    }

    private static Authentication storedAuthentication(HttpSession session) {
        try {
            return session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
                    instanceof SecurityContext context ? context.getAuthentication() : null;
        } catch (IllegalStateException ex) {
            return null;
        }
    }

    static void track(HttpSession session, SessionLifecycleService lifecycle, AccountSessionRegistry registry) {
        synchronized (session) {
            if (session.getAttribute(AUTHENTICATED_SESSION) == null) {
                registry.add(session);
                try {
                    session.setAttribute(AUTHENTICATED_SESSION, new SessionBinding(lifecycle, registry));
                } catch (IllegalStateException ex) {
                    registry.remove(session);
                    throw ex;
                }
            }
        }
    }

    static void invalidateOlderVersion(HttpSession session, UserAccountIdentifier accountId, long version) {
        var binding = bindingOf(session);
        if (binding == null) {
            return;
        }
        synchronized (binding) {
            var authentication = storedAuthentication(session);
            if (authentication != null && authentication.getPrincipal() instanceof AccountPrincipal principal
                    && principal.id().equals(accountId) && principal.securityVersion() < version) {
                try {
                    session.invalidate();
                } catch (IllegalStateException ex) {
                    // Logout or expiration already terminated this session.
                }
            }
        }
    }

    private static SessionBinding bindingOf(HttpSession session) {
        if (session == null) {
            return null;
        }
        try {
            return session.getAttribute(AUTHENTICATED_SESSION) instanceof SessionBinding binding ? binding : null;
        } catch (IllegalStateException ex) {
            return null;
        }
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

    private static final class SessionBinding implements HttpSessionBindingListener {

        private final SessionLifecycleService lifecycle;
        private final AccountSessionRegistry registry;
        private AccountPrincipal pendingRefresh;

        private SessionBinding(SessionLifecycleService lifecycle, AccountSessionRegistry registry) {
            this.lifecycle = lifecycle;
            this.registry = registry;
        }

        @Override
        public void valueUnbound(HttpSessionBindingEvent event) {
            var session = event.getSession();
            try {
                // Replacing an attribute also unbinds it, while the session is still valid.
                session.getCreationTime();
            } catch (IllegalStateException expired) {
                // Tomcat unbinds attributes during invalidation after marking the session invalid.
                registry.remove(session);
                lifecycle.onSessionEnded(session.getId());
            }
        }
    }
}
