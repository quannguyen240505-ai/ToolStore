package vn.edu.qnu.toolstore.account.security;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.csrf.CsrfException;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.SessionLifecycleService;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    public static final String LOGIN = "/login";
    static final String LOGOUT = "/logout";
    public static final String PASSWORD = "/account/password";
    public static final String LOGIN_EXPIRED = LOGIN + "?expired";
    private static final String[] PUBLIC_ASSETS = {"/css/**", "/webjars/bootstrap/5.3.8/**"};

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Qualifier("accountPrincipalLoader") UserDetailsService loader, PasswordEncoder encoder,
            AccountAccessService access, SessionLifecycleService sessions, AccountSessionRegistry registry) throws Exception {
        var provider = new DaoAuthenticationProvider(loader);
        provider.setPasswordEncoder(encoder);
        var redirects = new DefaultRedirectStrategy();

        return http
                .authenticationProvider(provider)
                .sessionManagement(config -> config.sessionFixation(fixation -> fixation.changeSessionId()))
                .requestCache(cache -> cache.disable())
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_ASSETS).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PUBLIC_ASSETS).permitAll()
                        .requestMatchers(HttpMethod.GET, "/", LOGIN).permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/").permitAll()
                        .requestMatchers(HttpMethod.GET, PASSWORD).authenticated()
                        .requestMatchers(HttpMethod.POST, PASSWORD).authenticated()
                        .requestMatchers(HttpMethod.GET, "/account", "/account/*/manage", "/account/*/edit",
                                "/account/*/lock", "/account/*/unlock", "/account/*/role", "/account/*/reset").hasRole("OWNER")
                        .requestMatchers(HttpMethod.POST, "/account", "/account/*/edit", "/account/*/lock",
                                "/account/*/unlock", "/account/*/role", "/account/*/reset").hasRole("OWNER")
                        .requestMatchers(HttpMethod.GET, "/products/new", "/products/*/edit",
                                "/products/*/activate", "/products/*/deactivate", "/products/*/price").hasAnyRole("OWNER", "MANAGER")
                        .requestMatchers(HttpMethod.POST, "/products", "/products/*/edit",
                                "/products/*/activate", "/products/*/deactivate", "/products/*/price").hasAnyRole("OWNER", "MANAGER")
                        .requestMatchers(HttpMethod.GET, "/products", "/products/*", "/products/*/image").authenticated()
                        .requestMatchers(HttpMethod.GET, "/inventory").hasAnyRole("OWNER", "MANAGER", "STAFF")
                        .requestMatchers(HttpMethod.POST, "/inventory/*/threshold").hasAnyRole("OWNER", "MANAGER")
                        .requestMatchers(HttpMethod.GET, "/inventory/receipts", "/inventory/receipts/new", "/inventory/receipts/*").hasAnyRole("OWNER", "MANAGER")
                        .requestMatchers(HttpMethod.POST, "/inventory/receipts", "/inventory/receipts/*/add", "/inventory/receipts/*/update",
                                "/inventory/receipts/*/remove", "/inventory/receipts/*/note", "/inventory/receipts/*/cancel",
                                "/inventory/receipts/*/confirm").hasAnyRole("OWNER", "MANAGER")
                        // UC-CART-01 và UC-SALE-01: chỉ mở đúng route đã thống nhất cho STAFF.
                        .requestMatchers(HttpMethod.GET, "/cart", "/sale/checkout", "/sale/result").hasRole("STAFF")
                        .requestMatchers(HttpMethod.POST, "/cart/mutate", "/sale/prepare", "/sale/start",
                                "/sale/method", "/sale/cash", "/sale/transfer", "/sale/confirm", "/sale/end").hasRole("STAFF")
                        .requestMatchers(HttpMethod.GET, "/orders", "/orders/lookup", "/orders/*").hasAnyRole("OWNER", "MANAGER", "STAFF")
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) -> {
                            if (PASSWORD.equals(request.getServletPath()) || exception instanceof InvalidAccountSession) {
                                redirects.sendRedirect(request, response, LOGIN);
                            } else {
                                response.sendError(403);
                            }
                        })
                        .accessDeniedHandler((request, response, exception) -> {
                            var path = request.getServletPath();
                            if (exception instanceof CsrfException && (LOGOUT.equals(path) || PASSWORD.equals(path))
                                    && request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid()) {
                                redirects.sendRedirect(request, response, LOGIN_EXPIRED);
                            } else {
                                response.sendError(403);
                            }
                        }))
                .formLogin(form -> form.loginPage(LOGIN)
                        .failureHandler((request, response, exception) -> {
                            String failure = "?error";
                            var username = request.getParameter("username");
                            var password = request.getParameter("password");
                            boolean missingUsername = username == null || username.isBlank();
                            boolean missingPassword = password == null || password.isEmpty();
                            if (missingUsername || missingPassword) {
                                failure = missingUsername ? "?usernameRequired" : "?passwordRequired";
                                if (missingUsername && missingPassword) {
                                    failure += "&passwordRequired";
                                }
                            } else if (exception instanceof AuthenticationServiceException) {
                                failure = "?unavailable";
                            }
                            redirects.sendRedirect(request, response, LOGIN + failure);
                        })
                        .successHandler((request, response, authentication) -> {
                            AccountSession.track(request.getSession(), sessions, registry);
                            // The session guard checks the current flag on the redirected request.
                            redirects.sendRedirect(request, response, "/");
                        })
                        .permitAll())
                .logout(logout -> logout.logoutUrl(LOGOUT)
                        .logoutSuccessUrl(LOGIN + "?logout")
                        .deleteCookies("JSESSIONID"))
                .addFilterBefore(new SessionGuardFilter(access), LogoutFilter.class)
                .build();
    }
}
