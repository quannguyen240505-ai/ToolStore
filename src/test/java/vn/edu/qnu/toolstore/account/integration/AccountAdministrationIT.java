package vn.edu.qnu.toolstore.account.integration;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.salespointframework.core.DataInitializer;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.SessionEndedEvent;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS, properties = {
                "TOOLSTORE_OWNER_USERNAME=acc-admin-it-owner",
                "TOOLSTORE_OWNER_FULL_NAME=Chủ cửa hàng kiểm thử",
                "TOOLSTORE_OWNER_EMAIL=acc-admin-it-owner@example.test",
                "TOOLSTORE_OWNER_PHONE=0954060099",
                "TOOLSTORE_OWNER_PASSWORD=" + AccountAdministrationIT.OWNER_PASSWORD
        })
@ActiveProfiles("test")
@Import({TestDatabaseGuard.class, AccountAdministrationIT.EventConfiguration.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccountAdministrationIT {

    static final String OWNER_PASSWORD = "fixture-owner-only";
    private static final String FIXTURE_PASSWORD = "fixture-managed-only";
    private static final String OWNER_USERNAME = "acc-admin-it-owner";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern CREDENTIAL = Pattern.compile("id=\"temporary-credential\"[^>]*value=\"([^\"]+)\"");
    private static final AtomicInteger PHONES = new AtomicInteger();
    private final List<UserAccountIdentifier> fixtures = new ArrayList<>();

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired EndedSessions events;
    @Autowired @Qualifier("ownerInitializer") DataInitializer initializer;

    @AfterEach
    void cleanFixtures() {
        fixtures.forEach(this::deleteFixture);
        fixtures.clear();
    }

    @AfterAll
    void cleanOwner() {
        users.findByUsername(OWNER_USERNAME).ifPresent(owner -> deleteFixture(owner.getId()));
    }

    @Test
    void bootstrapsOneOwnerAndProtectsReadAndWriteRoutes() throws Exception {
        var ownerAccount = users.findByUsername(OWNER_USERNAME).orElseThrow();
        initializer.initialize();
        assertEquals(ownerAccount.getId(), users.findByUsername(OWNER_USERNAME).orElseThrow().getId());
        assertEquals(1L, users.findAll().stream().filter(account -> account.hasRole(AccountRoles.OWNER)).count());
        assertFalse(profiles.findById(ownerAccount.getId()).orElseThrow().mustChangePassword());

        var active = register(AccountRoles.MANAGER, false, true);
        var locked = register(AccountRoles.STAFF, false, false);
        var activeStaff = register(AccountRoles.STAFF, false, true);
        var temporary = register(AccountRoles.STAFF, true, true);
        try (var owner = owner(); var guest = new Browser(); var manager = new Browser(); var staff = new Browser()) {
            var page = owner.get("/account");
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains(active.getUsername()));
            assertTrue(page.body().contains(locked.getUsername()));
            assertTrue(page.body().contains("Đã khóa"));
            assertTrue(page.body().contains("Cần đổi mật khẩu tạm"));
            assertFalse(page.body().contains(OWNER_USERNAME));
            assertFalse(page.body().contains(FIXTURE_PASSWORD));
            var ownerHome = owner.get("/");
            assertEquals(200, ownerHome.statusCode());
            assertTrue(ownerHome.body().contains("Truy cập nhanh"));
            assertTrue(ownerHome.body().contains("href=\"/account\""));
            assertTrue(ownerHome.body().contains("href=\"/products\""));
            assertTrue(ownerHome.body().contains("href=\"/inventory\""));
            var guestForbidden = guest.getHtml("/account");
            assertEquals(403, guestForbidden.statusCode());
            assertTrue(guestForbidden.body().contains("Bạn không có quyền truy cập"));
            assertTrue(guestForbidden.body().contains("Đến trang đăng nhập"));
            assertEquals(403, owner.postWithoutCsrf("/account", createFields("no-csrf", "no-csrf@example.test", "0954060002")).statusCode());
            assertRedirect("/", manager.login(active.getUsername(), FIXTURE_PASSWORD));
            var managerHome = manager.get("/");
            assertEquals(200, managerHome.statusCode());
            assertTrue(managerHome.body().contains("Truy cập nhanh"));
            assertFalse(managerHome.body().contains("href=\"/account\""));
            var managerForbidden = manager.getHtml("/account");
            assertEquals(403, managerForbidden.statusCode());
            assertTrue(managerForbidden.body().contains("Bạn không có quyền truy cập"));
            assertTrue(managerForbidden.body().contains("Về trang chủ"));
            assertEquals(403, manager.post("/account/" + locked.getId() + "/unlock", Map.of(), manager.get("/account/password")).statusCode());
            assertRedirect("/", staff.login(activeStaff.getUsername(), FIXTURE_PASSWORD));
            var staffHome = staff.get("/");
            assertEquals(200, staffHome.statusCode());
            assertTrue(staffHome.body().contains("Truy cập nhanh"));
            assertTrue(staffHome.body().contains("href=\"/inventory\""));
            assertFalse(staffHome.body().contains("href=\"/account\""));
            assertEquals(403, staff.get("/account").statusCode());
            assertEquals(403, staff.post("/account/" + locked.getId() + "/reset", Map.of(), staff.get("/account/password")).statusCode());
            assertRedirect("/login?logout", staff.post("/logout", Map.of(), staff.get("/account/password")));
            assertRedirect("/", staff.login(temporary.getUsername(), FIXTURE_PASSWORD));
            assertRedirect("/account/password?restricted", staff.get("/account"));
        }
    }

    @Test
    void simultaneousOwnerCreatesCannotRecordTwoAccountsWithTheSameUsername() throws Exception {
        try (var first = owner(); var second = owner(); var workers = Executors.newFixedThreadPool(2)) {
            var firstForm = first.get("/account?dialog=create");
            var secondForm = second.get("/account?dialog=create");
            var start = new CountDownLatch(1);
            var firstWrite = workers.submit(() -> {
                start.await();
                return first.post("/account", createFields("acc-concurrent", "first@example.test", "0954060030"), firstForm);
            });
            var secondWrite = workers.submit(() -> {
                start.await();
                return second.post("/account", createFields("ACC-CONCURRENT", "second@example.test", "0954060031"), secondForm);
            });
            start.countDown();
            var results = List.of(firstWrite.get(15, TimeUnit.SECONDS), secondWrite.get(15, TimeUnit.SECONDS));
            var account = users.findByUsername("acc-concurrent").orElseThrow();
            fixtures.add(account.getId());
            assertEquals(List.of(200, 400), results.stream().map(HttpResponse::statusCode).sorted().toList());
            var rejected = results.stream().filter(response -> response.statusCode() == 400).findFirst().orElseThrow();
            assertTrue(rejected.body().contains("Tên đăng nhập đã tồn tại."));
            assertFalse(rejected.body().contains("temporary-credential"));
            assertTrue(profiles.findById(account.getId()).orElseThrow().mustChangePassword());
        }
    }

    @Test
    void createsAndUpdatesAccountsWithCanonicalContactsAndOneTimeCredential() throws Exception {
        try (var owner = owner()) {
            var create = owner.get("/account?dialog=create");
            assertTrue(create.body().contains("Tạo tài khoản nội bộ"));
            var response = owner.post("/account", createFields("  ACC-CANONICAL  ", "  NEW@EXAMPLE.TEST  ", "+84954060001"), create);
            assertEquals(200, response.statusCode());
            var account = users.findByUsername("acc-canonical").orElseThrow();
            fixtures.add(account.getId());
            var profile = profiles.findById(account.getId()).orElseThrow();
            assertEquals("new@example.test", account.getEmail());
            assertEquals("0954060001", profile.phone());
            assertTrue(profile.mustChangePassword());
            assertTrue(account.isEnabled());
            assertTrue(account.hasRole(AccountRoles.STAFF));
            var secret = credential(response);
            assertFalse(owner.get("/account").body().contains(secret));
            assertFalse(response.body().contains(account.getPassword().toString()));

            var target = "/account/" + account.getId();
            assertRedirect("/account?done=lock", owner.post(target + "/lock", Map.of(), owner.get(target + "/lock")));
            var conflict = owner.post("/account", createFields("ACC-CANONICAL", "NEW@example.test", "0954060001"), create);
            assertEquals(400, conflict.statusCode());
            assertTrue(conflict.body().contains("Tên đăng nhập đã tồn tại."));
            assertTrue(conflict.body().contains("Email đã được sử dụng."));
            assertTrue(conflict.body().contains("Số điện thoại đã được sử dụng."));

            var other = register(AccountRoles.STAFF, false, true);
            var otherProfile = profiles.findById(other.getId()).orElseThrow();
            var edit = owner.get(target + "/edit");
            var duplicate = owner.post(target + "/edit", Map.of("fullName", "Trùng", "email", other.getEmail(),
                    "phone", otherProfile.phone()), edit);
            assertEquals(400, duplicate.statusCode());
            assertTrue(duplicate.body().contains("Email đã được sử dụng."));
            assertTrue(duplicate.body().contains("Số điện thoại đã được sử dụng."));
            assertEquals(400, owner.post(target + "/edit", Map.of("fullName", "Không ghi", "email", account.getEmail(),
                    "phone", profile.phone(), "username", "edited-name"), edit).statusCode());

            assertRedirect("/account?done=edit", owner.post(target + "/edit", Map.of("fullName", "Tên sửa",
                    "email", " NEW@example.test ", "phone", "+84954060001"), edit));
            var reloaded = users.get(account.getId()).orElseThrow();
            var reloadedProfile = profiles.findById(account.getId()).orElseThrow();
            assertEquals("acc-canonical", reloaded.getUsername());
            assertFalse(reloaded.isEnabled());
            assertEquals(account.getPassword(), reloaded.getPassword());
            assertEquals("Tên sửa", reloadedProfile.fullName());
            assertEquals(profile.createdAt(), reloadedProfile.createdAt());
            assertEquals(1L, reloadedProfile.securityVersion());
        }
    }

    @Test
    void lockAndRoleChangeInvalidateSessionsWithoutRestoringThemOnUnlock() throws Exception {
        var account = register(AccountRoles.STAFF, false, true);
        var target = "/account/" + account.getId();
        try (var owner = owner(); var staff = new Browser()) {
            assertRedirect("/", staff.login(account.getUsername(), FIXTURE_PASSWORD));
            String initialSession = staff.sessionId();
            var lockPage = owner.get(target + "/lock");
            assertRedirect("/account?done=lock", owner.post(target + "/lock", Map.of(), lockPage));
            assertTrue(events.sessions.contains(initialSession), "Lock commits before invalidating the session");
            assertRedirect("/login?expired", staff.get("/account/password"));
            assertEquals(409, owner.post(target + "/lock", Map.of(), lockPage).statusCode());
            assertEquals(1L, profiles.findById(account.getId()).orElseThrow().securityVersion());
            assertRedirect("/login?error", staff.login(account.getUsername(), FIXTURE_PASSWORD));

            assertRedirect("/account?done=unlock", owner.post(target + "/unlock", Map.of(), owner.get(target + "/unlock")));
            staff.cookies.getCookieStore().removeAll();
            assertRedirect("/login?expired", staff.getWithSession("/account/password", initialSession));
            assertRedirect("/", staff.login(account.getUsername(), FIXTURE_PASSWORD));
            String unlockedSession = staff.sessionId();
            var rolePage = owner.get(target + "/role");
            assertEquals(400, owner.post(target + "/role", Map.of("role", "OWNER"), rolePage).statusCode());
            assertRedirect("/account?done=role", owner.post(target + "/role", Map.of("role", "MANAGER"), rolePage));
            assertTrue(events.sessions.contains(unlockedSession));
            assertRedirect("/login?expired", staff.get("/account/password"));
            assertRedirect("/", staff.login(account.getUsername(), FIXTURE_PASSWORD));
            assertTrue(staff.get("/").body().contains("Quản lý"));
            assertFalse(staff.get("/").body().contains("Bán hàng tại quầy"));
            assertEquals(2L, profiles.findById(account.getId()).orElseThrow().securityVersion());

            String ownerPath = "/account/" + users.findByUsername(OWNER_USERNAME).orElseThrow().getId();
            assertEquals(404, owner.post(ownerPath + "/lock", Map.of(), owner.get("/account")).statusCode());
        }
    }

    @Test
    void rejectsRedundantStateTransitionsInvalidFormsAndOutOfScopeTargets() throws Exception {
        var account = register(AccountRoles.STAFF, false, true);
        var target = "/account/" + account.getId();
        var ownerPath = "/account/" + users.findByUsername(OWNER_USERNAME).orElseThrow().getId();
        try (var owner = owner(); var staff = new Browser()) {
            assertRedirect("/", staff.login(account.getUsername(), FIXTURE_PASSWORD));
            String activeSession = staff.sessionId();

            var managePage = owner.get(target + "/manage");
            assertEquals(200, managePage.statusCode());
            assertEquals(404, owner.get("/account/" + UUID.randomUUID() + "/manage").statusCode());
            assertEquals(404, owner.get(ownerPath + "/manage").statusCode());

            // Unlocking an already-active account must return 409 without revoking sessions.
            assertEquals(409, owner.post(target + "/unlock", Map.of(), managePage).statusCode());
            assertEquals(0L, profiles.findById(account.getId()).orElseThrow().securityVersion());
            assertEquals(200, staff.get("/account/password").statusCode());
            assertEquals(activeSession, staff.sessionId());

            // Changing role to the current role must return 409 without revoking sessions.
            assertEquals(409, owner.post(target + "/role", Map.of("role", "STAFF"), owner.get(target + "/role")).statusCode());
            assertEquals(0L, profiles.findById(account.getId()).orElseThrow().securityVersion());
            assertEquals(200, staff.get("/account/password").statusCode());

            // Updating contact must reject role injection.
            var editPage = owner.get(target + "/edit");
            assertEquals(400, owner.post(target + "/edit", Map.of("fullName", "Tên mới",
                    "email", account.getEmail(), "phone", profiles.findById(account.getId()).orElseThrow().phone(),
                    "role", "MANAGER"), editPage).statusCode());
            assertTrue(users.get(account.getId()).orElseThrow().hasRole(AccountRoles.STAFF));

            // Invalid create form must return 400, preserve submitted inputs, and never issue a credential.
            var createPage = owner.get("/account?dialog=create");
            var invalid = owner.post("/account", Map.of("username", "invalid-form-user", "fullName", " ",
                    "email", "not-an-email", "phone", "12345", "role", "OWNER"), createPage);
            assertEquals(400, invalid.statusCode());
            assertTrue(invalid.body().contains("invalid-form-user"));
            assertTrue(invalid.body().contains("Vui lòng nhập họ tên."));
            assertTrue(invalid.body().contains("Email không đúng định dạng."));
            assertTrue(invalid.body().contains("Chọn vai trò Quản lý hoặc Nhân viên bán hàng."));
            assertFalse(invalid.body().contains("temporary-credential"));
            assertTrue(users.findByUsername("invalid-form-user").isEmpty());
        }
    }

    @Test
    void resetsActiveAndLockedAccountsWithoutChangingTheirRoleOrEnabledState() throws Exception {
        var account = register(AccountRoles.MANAGER, false, true);
        var locked = register(AccountRoles.STAFF, false, false);
        try (var owner = owner(); var manager = new Browser(); var staff = new Browser()) {
            assertRedirect("/", manager.login(account.getUsername(), FIXTURE_PASSWORD));
            String oldSession = manager.sessionId();
            String target = "/account/" + account.getId();
            var resetPage = owner.get(target + "/reset");
            assertEquals(403, owner.postWithoutCsrf(target + "/reset", Map.of()).statusCode());
            var secret = credential(owner.post(target + "/reset", Map.of(), resetPage));
            assertTrue(events.sessions.contains(oldSession));
            assertRedirect("/login?expired", manager.get("/account/password"));
            assertRedirect("/login?error", manager.login(account.getUsername(), FIXTURE_PASSWORD));
            assertRedirect("/", manager.login(account.getUsername(), secret));
            assertRedirect("/account/password", manager.get("/"));
            assertTrue(users.get(account.getId()).orElseThrow().hasRole(AccountRoles.MANAGER));
            assertTrue(users.get(account.getId()).orElseThrow().isEnabled());

            String lockedTarget = "/account/" + locked.getId();
            String lockedSecret = credential(owner.post(lockedTarget + "/reset", Map.of(), owner.get(lockedTarget + "/reset")));
            assertFalse(users.get(locked.getId()).orElseThrow().isEnabled());
            assertTrue(users.get(locked.getId()).orElseThrow().hasRole(AccountRoles.STAFF));
            assertRedirect("/login?error", staff.login(locked.getUsername(), lockedSecret));
            assertRedirect("/account?done=unlock",
                    owner.post(lockedTarget + "/unlock", Map.of(), owner.get(lockedTarget + "/unlock")));
            assertRedirect("/", staff.login(locked.getUsername(), lockedSecret));
            assertRedirect("/account/password", staff.get("/"));
        }
    }

    @Test
    void failedWritesRollBackSalespointChangesAndKeepExistingSessions() throws Exception {
        var account = register(AccountRoles.STAFF, false, true);
        var fixtureId = UUID.fromString(account.getId().toString());
        try (var owner = owner(); var staff = new Browser()) {
            assertRedirect("/", staff.login(account.getUsername(), FIXTURE_PASSWORD));
            String session = staff.sessionId();
            jdbc.execute("""
                    ALTER TABLE account_profile ADD CONSTRAINT it_acc_admin_rollback
                    CHECK (phone <> '0954060060' AND (account_id <> '%s' OR security_version = 0))
                    """.formatted(fixtureId));
            try {
                var failedCreate = owner.post("/account", createFields("acc-rollback", "rollback@example.test", "0954060060"),
                        owner.get("/account?dialog=create"));
                assertEquals(503, failedCreate.statusCode());
                assertFalse(failedCreate.body().contains("temporary-credential"));
                assertTrue(users.findByUsername("acc-rollback").isEmpty());

                var path = "/account/" + account.getId() + "/reset";
                var failedReset = owner.post(path, Map.of(), owner.get(path));
                assertEquals(503, failedReset.statusCode());
                assertFalse(failedReset.body().contains("temporary-credential"));
                var profile = profiles.findById(account.getId()).orElseThrow();
                assertEquals(0L, profile.securityVersion());
                assertFalse(profile.mustChangePassword());
                assertEquals(account.getPassword(), users.get(account.getId()).orElseThrow().getPassword());
                assertEquals(200, staff.get("/account/password").statusCode());
                assertEquals(session, staff.sessionId());
                assertFalse(events.sessions.contains(session));
            } finally {
                jdbc.execute("ALTER TABLE account_profile DROP CHECK it_acc_admin_rollback");
            }
        }
    }

    @Test
    void showsCommittedCredentialWhenPostCommitListReloadFails() throws Exception {
        var target = register(AccountRoles.STAFF, false, true);
        var broken = register(AccountRoles.STAFF, false, true);
        try (var owner = owner(); var createdUser = new Browser(); var targetUser = new Browser()) {
            assertRedirect("/", targetUser.login(target.getUsername(), FIXTURE_PASSWORD));
            var createForm = owner.get("/account?dialog=create");
            var resetForm = owner.get("/account/" + target.getId() + "/reset");

            // Break listManagedAccounts() reload after commit without affecting the write transaction itself.
            jdbc.update("DELETE FROM account_profile WHERE account_id = ?", broken.getId().toString());

            var createResponse = owner.post("/account",
                    createFields("acc-post-commit", "post-commit@example.test", "0954060081"), createForm);
            var createdSecret = credential(createResponse);
            assertTrue(createResponse.body().contains("Tạo tài khoản thành công"));
            assertTrue(createResponse.body().contains("Không thể tải lại danh sách tài khoản lúc này."));
            assertFalse(createResponse.body().contains("Không thể hoàn tất thao tác"));
            var createdAccount = users.findByUsername("acc-post-commit").orElseThrow();
            fixtures.add(createdAccount.getId());
            assertRedirect("/", createdUser.login("acc-post-commit", createdSecret));
            assertRedirect("/account/password", createdUser.get("/"));

            var resetResponse = owner.post("/account/" + target.getId() + "/reset", Map.of(), resetForm);
            var resetSecret = credential(resetResponse);
            assertTrue(resetResponse.body().contains("Đặt lại mật khẩu thành công"));
            assertTrue(resetResponse.body().contains("Không thể tải lại danh sách tài khoản lúc này."));
            assertFalse(resetResponse.body().contains("Không thể hoàn tất thao tác"));
            assertRedirect("/login?expired", targetUser.get("/account/password"));
            assertRedirect("/", targetUser.login(target.getUsername(), resetSecret));
            assertRedirect("/account/password", targetUser.get("/"));
        }
    }

    private UserAccount register(Role role, boolean temporary, boolean enabled) {
        var username = "acc-admin-" + UUID.randomUUID();
        return transactions.execute(status -> {
            var account = users.create(username, UnencryptedPassword.of(FIXTURE_PASSWORD), username + "@example.test", role);
            fixtures.add(account.getId());
            if (!enabled) {
                account.setEnabled(false);
                account = users.save(account);
            }
            profiles.save(AccountProfileFixtures.profile(account, "091%07d".formatted(PHONES.incrementAndGet()), temporary));
            return account;
        });
    }

    private void deleteFixture(UserAccountIdentifier id) {
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM account_profile WHERE account_id = ?", id.toString());
            users.get(id).ifPresent(users::delete);
        });
    }

    private Browser owner() throws Exception {
        var browser = new Browser();
        assertRedirect("/", browser.login(OWNER_USERNAME, OWNER_PASSWORD));
        return browser;
    }

    private static Map<String, String> createFields(String username, String email, String phone) {
        return Map.of("username", username, "fullName", "QA tài khoản", "email", email, "phone", phone, "role", "STAFF");
    }

    private static String credential(HttpResponse<String> response) {
        assertEquals(200, response.statusCode());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        var derived = CREDENTIAL.matcher(response.body());
        assertTrue(derived.find(), "The credential must be returned in the successful POST");
        assertTrue(derived.group(1).length() >= 8);
        return derived.group(1);
    }

    private static void assertRedirect(String path, HttpResponse<String> response) {
        assertEquals(302, response.statusCode());
        var uri = URI.create(response.headers().firstValue("Location").orElseThrow());
        assertEquals(path, uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
    }

    private class Browser implements AutoCloseable {
        private final CookieManager cookies = new CookieManager();
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

        HttpResponse<String> get(String path) throws Exception {
            return send(HttpRequest.newBuilder(uri(path)).GET().build());
        }

        HttpResponse<String> getHtml(String path) throws Exception {
            return send(HttpRequest.newBuilder(uri(path)).header("Accept", "text/html").GET().build());
        }

        HttpResponse<String> getWithSession(String path, String session) throws Exception {
            return send(HttpRequest.newBuilder(uri(path)).header("Cookie", "JSESSIONID=" + session).GET().build());
        }

        HttpResponse<String> login(String username, String password) throws Exception {
            return post("/login", Map.of("username", username, "password", password), get("/login"));
        }

        HttpResponse<String> post(String path, Map<String, String> fields, HttpResponse<String> page) throws Exception {
            assertEquals(200, page.statusCode());
            var token = CSRF.matcher(page.body());
            assertTrue(token.find(), "A CSRF token should be provided by the rendered page");
            var form = new LinkedHashMap<>(fields);
            form.put("_csrf", token.group(1));
            return postWithoutCsrf(path, form);
        }

        HttpResponse<String> postWithoutCsrf(String path, Map<String, String> fields) throws Exception {
            var form = fields.entrySet().stream()
                    .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                            + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                    .collect(java.util.stream.Collectors.joining("&"));
            return send(HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form)).build());
        }

        String sessionId() {
            return cookies.getCookieStore().getCookies().stream()
                    .filter(cookie -> "JSESSIONID".equals(cookie.getName())).findFirst().orElseThrow().getValue();
        }

        private HttpResponse<String> send(HttpRequest request) throws Exception {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        @Override
        public void close() {
            client.close();
        }
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    static class EndedSessions {
        final ConcurrentLinkedQueue<String> sessions = new ConcurrentLinkedQueue<>();

        @EventListener
        void record(SessionEndedEvent event) {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            sessions.add(event.sessionId());
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EventConfiguration {
        @Bean
        EndedSessions endedSessions() {
            return new EndedSessions();
        }
    }
}
