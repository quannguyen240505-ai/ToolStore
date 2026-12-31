package vn.edu.qnu.toolstore.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.web.filter.OncePerRequestFilter;

class SessionGuardFilter extends OncePerRequestFilter {

    private final AccountAccessService access;
    private final DefaultRedirectStrategy redirects = new DefaultRedirectStrategy();

    SessionGuardFilter(AccountAccessService access) {
        this.access = access;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // CSRF runs before LogoutFilter. Ending the local session needs no database lookup.
        return "POST".equals(request.getMethod()) && SecurityConfig.LOGOUT.equals(request.getServletPath());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var path = request.getServletPath();
        if (path.startsWith("/css/") || path.startsWith("/webjars/bootstrap/5.3.8/")) {
            chain.doFilter(request, response);
            return;
        }

        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AccountPrincipal) {
            AccountContext context;
            try {
                context = access.requireAuthenticatedAccount();
            } catch (InvalidAccountSession ex) {
                redirects.sendRedirect(request, response, SecurityConfig.LOGIN_EXPIRED);
                return;
            }

            if (context.mustChangePassword() && !SecurityConfig.PASSWORD.equals(path)
                    && !SecurityConfig.LOGOUT.equals(path)) {
                redirects.sendRedirect(request, response, "/".equals(path) || SecurityConfig.LOGIN.equals(path)
                        ? SecurityConfig.PASSWORD : SecurityConfig.PASSWORD + "?restricted");
                return;
            }
            if (SecurityConfig.LOGIN.equals(path)) {
                redirects.sendRedirect(request, response, "/");
                return;
            }
        } else if (request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid()
                && !SecurityConfig.LOGIN.equals(path)) {
            redirects.sendRedirect(request, response, SecurityConfig.LOGIN_EXPIRED);
            return;
        }
        chain.doFilter(request, response);
    }
}
