package vn.edu.qnu.toolstore.account.integration;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.SessionEndedEvent;
import vn.edu.qnu.toolstore.account.SessionLifecycleService;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import({TestDatabaseGuard.class, AccountSessionIT.TestHooks.class})
class AccountSessionIT {

    private static final String PASSWORD = "local-fixture-pass";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private final List<UserAccountIdentifier> fixtures = new ArrayList<>();

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired AccountAccessService access;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired EndedSessions endedSessions;

    @AfterEach
    void dropOnlyTestFixtures() {
        for (var id : fixtures) {
            transactions.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", id.toString());
                users.get(id).ifPresent(users::delete);
            });
        }
    }

    @Test
    void loginCanonicalizesUsernameRotatesSessionAndClearsCredential() throws Exception {
        var owner = register(AccountRoles.OWNER, false, true);
        var browser = new Browser();
        var page = browser.get("/login");
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("ts-auth"));
        assertTrue(page.body().contains("autocomplete=\"username\""));
        assertTrue(page.body().contains("autocomplete=\"current-password\""));
        assertTrue(page.body().contains("id=\"toggle-password\""));
        String anonymousSession = browser.sessionId();

        var login = browser.submit("/login", credentials(owner.getUsername().toUpperCase(java.util.Locale.ROOT),
                PASSWORD), csrf(page));
        assertRedirect("/", login);
        assertNotEquals(anonymousSession, browser.sessionId());
        assertTrue(login.headers().allValues("Set-Cookie").stream()
                .anyMatch(cookie -> cookie.contains("HttpOnly") && cookie.contains("SameSite=Lax")));

        var home = browser.get("/");
        assertEquals(200, home.statusCode());
        assertTrue(home.body().contains("Nhân viên kiểm thử"));
        assertTrue(home.body().contains("Tài khoản"));
        assertFalse(home.body().contains("Bán hàng tại quầy"));
        assertFalse(home.body().contains(PASSWORD));

        var probe = browser.get("/account/password", "MANAGER", null);
        assertEquals(200, probe.statusCode());
        assertEquals("1800", probe.headers().firstValue("X-Test-Session-Interval").orElseThrow());
        assertEquals("true", probe.headers().firstValue("X-Test-Credentials-Erased").orElseThrow());
        assertEquals(403, browser.get("/account/password", "STAFF", null).statusCode());
    }

    @Test
    void rejectsMissingWrongUnknownLockedAndUnprofiledCredentials() throws Exception {
        var staff = register(AccountRoles.STAFF, false, true);
        var locked = register(AccountRoles.STAFF, false, true);
        var orphan = register(AccountRoles.STAFF, false, false);
        users.save(locked.setEnabled(false));

        var missing = new Browser();
        assertRedirect("/login?usernameRequired&passwordRequired", missing.login("", ""));
        assertTrue(missing.get("/login?usernameRequired&passwordRequired").body().contains("Vui lòng nhập username."));
        assertRedirect("/login?error", new Browser().login(staff.getUsername(), "incorrect"));
        assertRedirect("/login?error", new Browser().login("unknown-" + UUID.randomUUID(), PASSWORD));
        assertRedirect("/login?error", new Browser().login(locked.getUsername(), PASSWORD));
        assertRedirect("/login?error", new Browser().login(orphan.getUsername(), PASSWORD));
        assertRedirect("/login?error", new Browser().login(staff.getEmail(), PASSWORD));
        assertEquals(403, new Browser().submit("/login", credentials(staff.getUsername(), PASSWORD), null).statusCode());
    }

    @Test
    void loginRejectsAccentInsensitiveAliasesOutsideUsernameNormalization() throws Exception {
        var account = register(AccountRoles.STAFF, false, true, "révision-");
        String alias = account.getUsername().replace("é", "e");
        assertEquals(account.getId(), users.findByUsername(alias).orElseThrow().getId(),
                "The MySQL test collation would otherwise accept the alias");
        assertRedirect("/login?error", new Browser().login(alias, PASSWORD));
        assertRedirect("/", new Browser().login(account.getUsername().toUpperCase(java.util.Locale.ROOT), PASSWORD));
    }

    @Test
    void restrictsTemporaryPasswordSessionUntilSuccessfulChange() throws Exception {
        var staff = register(AccountRoles.STAFF, true, true);
        var browser = new Browser();
        assertRedirect("/", browser.login(staff.getUsername(), PASSWORD));
        assertRedirect("/account/password", browser.get("/"));
        assertRedirect("/account/password?restricted", browser.get("/products"));
        var page = browser.get("/account/password");
        assertTrue(page.body().contains("Cần đổi mật khẩu tạm trước khi làm nghiệp vụ."));
        assertEquals(403, browser.get("/account/password", "STAFF", null).statusCode());
        assertEquals(403, browser.submit("/account/password", "", null).statusCode());

        var reuse = browser.submit("/account/password", passwordForm(PASSWORD, PASSWORD, PASSWORD), csrf(page));
        assertEquals(200, reuse.statusCode());
        assertTrue(reuse.body().contains("Hãy nhập mật khẩu thay thế khác."));
        var wrong = browser.submit("/account/password", passwordForm("wrong-secret", "new-test-pass", "new-test-pass"), csrf(page));
        assertEquals(200, wrong.statusCode());
        assertTrue(wrong.body().contains("Không thể xác nhận mật khẩu hiện tại."));
        assertFalse(wrong.body().contains("wrong-secret"));

        var session = browser.sessionId();
        var replaced = browser.submit("/account/password", passwordForm(PASSWORD, "new-test-pass", "new-test-pass"), csrf(page));
        assertRedirect("/?passwordChanged", replaced);
        assertEquals(session, browser.sessionId());
        assertEquals(200, browser.get("/account/password", "STAFF", null).statusCode());
        assertEquals(403, browser.get("/account/password", "MANAGER", null).statusCode());
        assertRedirect("/login?error", new Browser().login(staff.getUsername(), PASSWORD));
        assertRedirect("/", new Browser().login(staff.getUsername(), "new-test-pass"));
    }

    @Test
    void replacingTemporaryPasswordRefreshesOnlyChangingSessionAfterCommit() throws Exception {
        var staff = register(AccountRoles.STAFF, true, true);
        var first = new Browser();
        var second = new Browser();
        assertRedirect("/", first.login(staff.getUsername(), PASSWORD));
        assertRedirect("/", second.login(staff.getUsername(), PASSWORD));
        var firstSession = first.sessionId();
        var secondSession = second.sessionId();
        assertNotEquals(firstSession, secondSession);
        assertRedirect("/account/password", first.get("/"));
        assertRedirect("/account/password", second.get("/"));
        assertEquals(403, second.get("/account/password", "STAFF", null).statusCode());

        var form = passwordForm(PASSWORD, "new-test-pass", "new-test-pass");
        // Make the profile update fail at flush, after Salespoint has written the new hash.
        var fixtureId = UUID.fromString(staff.getId().toString());
        jdbc.execute("""
                ALTER TABLE account_profile ADD CONSTRAINT it_reject_fixture_version
                CHECK (account_id <> '%s' OR security_version = 0)
                """.formatted(fixtureId));
        try {
            var failed = first.submit("/account/password", form, csrf(first.get("/account/password")));
            assertEquals(503, failed.statusCode());
            var unchanged = profiles.findById(staff.getId()).orElseThrow();
            assertTrue(unchanged.mustChangePassword());
            assertEquals(0L, unchanged.securityVersion());
            assertEquals(firstSession, first.sessionId());
            assertEquals(secondSession, second.sessionId());
            assertRedirect("/account/password", first.get("/"));
            assertRedirect("/account/password", second.get("/"));
            assertEquals(0, endedSessions.count(firstSession));
            assertEquals(0, endedSessions.count(secondSession));
            assertRedirect("/login?error", new Browser().login(staff.getUsername(), "new-test-pass"));
        } finally {
            jdbc.execute("ALTER TABLE account_profile DROP CHECK it_reject_fixture_version");
        }

        assertRedirect("/?passwordChanged", first.submit("/account/password", form, csrf(first.get("/account/password"))));
        var updated = profiles.findById(staff.getId()).orElseThrow();
        assertFalse(updated.mustChangePassword());
        assertEquals(1L, updated.securityVersion());
        assertEquals(firstSession, first.sessionId());
        var firstAccess = first.get("/account/password", "STAFF", null);
        assertEquals(200, firstAccess.statusCode());
        assertEquals("true", firstAccess.headers().firstValue("X-Test-Credentials-Erased").orElseThrow());
        assertRedirect("/login?expired", second.get("/account/password", "STAFF", null));
        assertEquals(0, endedSessions.count(firstSession));
        assertEquals(1, endedSessions.count(secondSession));
        assertRedirect("/login?error", new Browser().login(staff.getUsername(), PASSWORD));
        assertRedirect("/", second.login(staff.getUsername(), "new-test-pass"));

        var ordinaryChange = passwordForm("new-test-pass", "ordinary-test-pass", "ordinary-test-pass");
        assertRedirect("/?passwordChanged",
                first.submit("/account/password", ordinaryChange, csrf(first.get("/account/password"))));
        assertEquals(1L, profiles.findById(staff.getId()).orElseThrow().securityVersion());
        assertEquals(200, first.get("/account/password", "STAFF", null).statusCode());
        assertEquals(200, second.get("/account/password", "STAFF", null).statusCode());
    }

    @Test
    void logoutIsCsrfProtectedAndOnlyEndsCurrentSession() throws Exception {
        var staff = register(AccountRoles.STAFF, true, true);
        var first = new Browser();
        var second = new Browser();
        assertRedirect("/", first.login(staff.getUsername(), PASSWORD));
        assertRedirect("/", second.login(staff.getUsername(), PASSWORD));
        var page = first.get("/account/password");
        var oldSession = first.sessionId();

        assertEquals(403, first.get("/logout").statusCode());
        assertEquals(403, first.submit("/logout", "", null).statusCode());
        assertRedirect("/login?logout", first.submit("/logout", "", csrf(page)));
        assertRedirect("/login?expired", reuse(oldSession));
        assertEquals(200, second.get("/account/password").statusCode());
        assertEquals(1, endedSessions.count(oldSession));
    }

    @Test
    void logoutEndsTheLocalSessionEvenWhenTheAccountProfileIsMissing() throws Exception {
        var staff = register(AccountRoles.STAFF, false, true);
        var browser = new Browser();
        assertRedirect("/", browser.login(staff.getUsername(), PASSWORD));
        var page = browser.get("/account/password");
        var session = browser.sessionId();
        jdbc.update("DELETE FROM account_profile WHERE account_id = ?", staff.getId().toString());

        assertRedirect("/login?logout", browser.submit("/logout", "", csrf(page)));
        assertRedirect("/login?expired", reuse(session));
        assertEquals(1, endedSessions.count(session));
    }

    @Test
    void replacingTheBindingWhileTheSessionIsActiveDoesNotEndIt() throws Exception {
        var staff = register(AccountRoles.STAFF, false, true);
        var browser = new Browser();
        assertRedirect("/", browser.login(staff.getUsername(), PASSWORD));
        String session = browser.sessionId();
        var request = HttpRequest.newBuilder(uri("/account/password"))
                .header("X-Test-Rebind-Session", "true").GET().build();
        var page = browser.client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, page.statusCode());
        assertEquals(0, endedSessions.count(session));

        assertRedirect("/login?logout", browser.submit("/logout", "", csrf(page)));
        assertEquals(1, endedSessions.count(session));
    }

    @Test
    void timesOutInContainerAndDispatchesSessionEndedOnce() throws Exception {
        var staff = register(AccountRoles.STAFF, false, true);
        var browser = new Browser();
        assertRedirect("/", browser.login(staff.getUsername(), PASSWORD));
        String session = browser.sessionId();
        assertEquals(200, browser.get("/account/password", null, "1").statusCode());
        Thread.sleep(1250);
        assertRedirect("/login?expired", reuse(session));
        assertEquals(1, endedSessions.count(session));
    }

    @Test
    void versionChangeRejectsAllOldSessionsEvenAfterAccountIsEnabledAgain() throws Exception {
        var staff = register(AccountRoles.STAFF, false, true);
        var first = new Browser();
        var second = new Browser();
        assertRedirect("/", first.login(staff.getUsername(), PASSWORD));
        assertRedirect("/", second.login(staff.getUsername(), PASSWORD));
        var firstId = first.sessionId();
        var secondId = second.sessionId();

        transactions.executeWithoutResult(status -> {
            profiles.lockById(staff.getId()).orElseThrow();
            users.save(staff.setEnabled(false));
            jdbc.update("UPDATE account_profile SET security_version = security_version + 1 WHERE account_id = ?",
                    staff.getId().toString());
        });
        assertRedirect("/login?expired", first.get("/account/password"));
        users.save(staff.setEnabled(true));
        assertRedirect("/login?expired", second.get("/account/password"));
        assertEquals(1, endedSessions.count(firstId));
        assertEquals(1, endedSessions.count(secondId));
        assertRedirect("/", new Browser().login(staff.getUsername(), PASSWORD));
    }

    @Test
    void acceptedCheckoutRechecksStaffAndRefreshesNameInsideWriteTransaction() {
        var staff = register(AccountRoles.STAFF, false, true);
        var accepted = new AccountContext(staff.getId(), "Old snapshot", AccountRoles.STAFF, 0, false);
        assertThrows(IllegalTransactionStateException.class, () -> access.recheckForWrite(accepted));

        transactions.executeWithoutResult(status -> {
            // Keep an earlier read in the persistence context to verify refresh under the lock.
            assertEquals("Nhân viên kiểm thử", profiles.findById(staff.getId()).orElseThrow().fullName());
            jdbc.update("UPDATE account_profile SET full_name = ? WHERE account_id = ?",
                    "Tên hiện hành", staff.getId().toString());
            access.recheckForWrite(accepted);
            assertEquals("Tên hiện hành", accepted.fullName());
        });

        var wrongRole = new AccountContext(staff.getId(), null, AccountRoles.MANAGER, 0, false);
        assertThrows(AccessDeniedException.class,
                () -> transactions.executeWithoutResult(status -> access.recheckForWrite(wrongRole)));
        jdbc.update("UPDATE account_profile SET must_change_password = true WHERE account_id = ?", staff.getId().toString());
        assertThrows(AccessDeniedException.class,
                () -> transactions.executeWithoutResult(status -> access.recheckForWrite(accepted)));
        jdbc.update("UPDATE account_profile SET must_change_password = false WHERE account_id = ?", staff.getId().toString());
        users.save(staff.setEnabled(false));
        assertThrows(AccessDeniedException.class,
                () -> transactions.executeWithoutResult(status -> access.recheckForWrite(accepted)));
        users.save(staff.setEnabled(true));
        jdbc.update("UPDATE account_profile SET security_version = 1 WHERE account_id = ?", staff.getId().toString());
        assertThrows(AccessDeniedException.class,
                () -> transactions.executeWithoutResult(status -> access.recheckForWrite(accepted)));
    }

    private UserAccount register(Role role, boolean temporary, boolean withProfile) {
        return register(role, temporary, withProfile, "acc-");
    }

    private UserAccount register(Role role, boolean temporary, boolean withProfile, String usernamePrefix) {
        String unique = UUID.randomUUID().toString();
        return transactions.execute(status -> {
            var account = users.create(usernamePrefix + unique, UnencryptedPassword.of(PASSWORD),
                    unique + "@fixture.test", role);
            fixtures.add(account.getId());
            if (withProfile) {
                profiles.save(AccountProfileFixtures.profile(account, unique, temporary));
            }
            return account;
        });
    }

    private static String csrf(HttpResponse<String> page) {
        assertEquals(200, page.statusCode(), "Expected the form page to render");
        var token = CSRF.matcher(page.body());
        assertTrue(token.find(), "Expected a CSRF token in the rendered form");
        return token.group(1);
    }

    private static void assertRedirect(String destination, HttpResponse<?> response) {
        assertEquals(302, response.statusCode(), () -> "Expected redirect to " + destination);
        var location = URI.create(response.headers().firstValue("Location").orElseThrow());
        var actual = location.getPath() + (location.getQuery() == null ? "" : "?" + location.getQuery());
        assertEquals(destination, actual);
    }

    private HttpResponse<String> reuse(String sessionId) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(uri("/account/password"))
                    .header("Cookie", "JSESSIONID=" + sessionId).GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static String credentials(String user, String password) {
        return "username=" + encode(user) + "&password=" + encode(password);
    }

    private static String passwordForm(String current, String next, String confirm) {
        return "current=" + encode(current) + "&newPassword=" + encode(next) + "&confirmation=" + encode(confirm);
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private class Browser {
        private final CookieManager cookies = new CookieManager();
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

        HttpResponse<String> login(String user, String password) throws Exception {
            return submit("/login", credentials(user, password), csrf(get("/login")));
        }

        HttpResponse<String> get(String path) throws Exception {
            return get(path, null, null);
        }

        HttpResponse<String> get(String path, String role, String newTimeout) throws Exception {
            var request = HttpRequest.newBuilder(uri(path)).GET();
            if (role != null) {
                request.header("X-Test-Role", role);
            }
            if (newTimeout != null) {
                request.header("X-Test-Timeout", newTimeout);
            }
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> submit(String path, String form, String token) throws Exception {
            var body = token == null ? form : form + "&_csrf=" + encode(token);
            return client.send(HttpRequest.newBuilder(uri(path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }

        String sessionId() {
            return cookies.getCookieStore().getCookies().stream()
                    .filter(cookie -> cookie.getName().equals("JSESSIONID"))
                    .findFirst().orElseThrow().getValue();
        }
    }

    static class EndedSessions {
        private final ConcurrentLinkedQueue<String> sessions = new ConcurrentLinkedQueue<>();

        @EventListener
        void record(SessionEndedEvent event) {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            sessions.add(event.sessionId());
        }

        long count(String sessionId) {
            return sessions.stream().filter(sessionId::equals).count();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestHooks {

        @Bean
        EndedSessions endedSessions() {
            return new EndedSessions();
        }

        @Bean
        WebMvcConfigurer accountProbe(AccountAccessService access, TransactionTemplate transactions) {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                        @Override
                        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                                throws Exception {
                            var principal = (UserDetails) SecurityContextHolder.getContext()
                                    .getAuthentication().getPrincipal();
                            var session = request.getSession(false);
                            response.setHeader("X-Test-Session-Interval", String.valueOf(session.getMaxInactiveInterval()));
                            response.setHeader("X-Test-Credentials-Erased", String.valueOf(principal.getPassword() == null));
                            String role = request.getHeader("X-Test-Role");
                            if (role != null) {
                                try {
                                    var context = access.requireRole(Role.of(role));
                                    transactions.executeWithoutResult(status -> access.recheckForWrite(context));
                                } catch (AccessDeniedException ex) {
                                    response.sendError(403);
                                    return false;
                                }
                            }
                            if ("1".equals(request.getHeader("X-Test-Timeout"))) {
                                session.setMaxInactiveInterval(1);
                            }
                            if ("true".equals(request.getHeader("X-Test-Rebind-Session"))) {
                                String key = SessionLifecycleService.class.getName();
                                var binding = session.getAttribute(key);
                                session.setAttribute(key, new Object());
                                session.setAttribute(key, binding);
                            }
                            return true;
                        }
                    }).addPathPatterns("/account/password");
                }
            };
        }
    }
}
