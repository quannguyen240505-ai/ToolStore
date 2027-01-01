package vn.edu.qnu.toolstore.sale.service;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.cart.support.CartSaleBrowser;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.salespointframework.quantity.Quantity;
import org.salespointframework.accountancy.OrderPaymentEntry;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutPage;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.sale.repository.CheckoutAttemptRepository;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import({TestDatabaseGuard.class, SaleAccountHandoffIT.T1Probe.class})
class SaleAccountHandoffIT {

    private static final String PASSWORD = "local-sale-handoff";
    private static final String FIRST_ACCEPTED = "X-Test-First-Accepted";
    private static final String CHECKOUT_STATE = "X-Test-Checkout-State";
    private final List<UserAccountIdentifier> accounts = new ArrayList<>();
    private final List<UUID> attemptIds = new ArrayList<>();

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManager entityManager;
    @Autowired StaffCartRepository carts;
    @Autowired CheckoutAttemptRepository attempts;
    @Autowired SaleFinalizer finalizer;
    @Autowired JdbcTemplate jdbc;
    @Autowired ToolProductCatalog catalog;
    @Autowired InventoryStockAccess inventoryAccess;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired InventoryMetadataRepository metadata;
    private final List<ProductIdentifier> productFixtures = new ArrayList<>();

    @BeforeEach
    void requireDedicatedSchema() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
    }

    @AfterEach
    void cleanFixtures() {
        transactions.executeWithoutResult(status -> {
            for (var id : attemptIds) {
                var orders = entityManager.createQuery("select o from ToolStoreOrder o where o.attemptId = :id",
                        ToolStoreOrder.class).setParameter("id", id).getResultList();
                for (var order : orders) {
                    entityManager.createQuery("select e from OrderPaymentEntry e where e.orderIdentifier = :id",
                            OrderPaymentEntry.class).setParameter("id", order.getId()).getResultList()
                            .forEach(entityManager::remove);
                    entityManager.remove(order);
                }
            }
            entityManager.flush();
            for (var id : attemptIds) {
                var attempt = entityManager.find(CheckoutAttempt.class, id);
                if (attempt != null) entityManager.remove(attempt);
            }
            entityManager.flush();
            for (var id : accounts) {
                carts.findByOwnerId(id).ifPresent(entityManager::remove);
                entityManager.flush();
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", id.toString());
                users.get(id).ifPresent(users::delete);
            }
            for (var pid : productFixtures) {
                metadata.deleteById(pid);
                inventory.findByProductIdentifier(pid).ifPresent(inventory::delete);
                entityManager.flush();
                catalog.findById(pid).ifPresent(catalog::delete);
            }
        });
    }

    @Test
    void nativeOrderCompletesExactlyOnceAndRollbackPreservesStockCartAndOrder() throws Exception {
        var staff = register();
        var product = saleProduct();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId(), product.getId(), product.getSku());
            var accepted = acceptInRealSession(browser, id);
            browser.logout();

            // Lỗi sau khi ghi cả Order, listener tồn, metadata và giỏ: rollback toàn bộ.
            transactions.executeWithoutResult(status -> {
                var result = finalizer.finalizeAccepted(id, accepted);
                assertEquals(CheckoutState.COMPLETED, result.getState());
                assertEquals(3, inventory.findByProductIdentifier(product.getId()).orElseThrow()
                        .getQuantity().getAmount().intValueExact());
                status.setRollbackOnly();
            });
            transactions.executeWithoutResult(status -> {
                assertEquals(0L, entityManager.createQuery("select count(o) from ToolStoreOrder o where o.attemptId = :id",
                        Long.class).setParameter("id", id).getSingleResult());
                assertEquals(5, inventory.findByProductIdentifier(product.getId()).orElseThrow()
                        .getQuantity().getAmount().intValueExact());
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.PROCESSING, attempt.getState());
                assertEquals(2, carts.findById(attempt.getCartId()).orElseThrow().lines().getFirst().getQuantity());
            });
            // Chỉ gate biết rollback, không replay T2 trong production. Ghi FAILED ở tx mới.
            assertEquals(CheckoutState.FAILED, finalizer.markFailed(id, "Fixture rollback").getState());
            assertEquals(CheckoutState.FAILED, finalizer.markFailed(id, "Không ghi đè").getState());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals("Fixture rollback", attempt.getResult().getMessage());
                assertEquals(5, inventory.findByProductIdentifier(product.getId()).orElseThrow()
                        .getQuantity().getAmount().intValueExact());
                assertEquals(2, carts.findById(attempt.getCartId()).orElseThrow().lines().getFirst().getQuantity());
            });
        }
    }

    @Test
    void committedOrderKeepsSnapshotAndDuplicateReturnsSameResultWithoutReducingStockAgain() throws Exception {
        var staff = register();
        var product = saleProduct();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId(), product.getId(), product.getSku());
            var accepted = acceptInRealSession(browser, id);
            browser.logout();
            var completed = transactions.execute(status -> finalizer.finalizeAccepted(id, accepted));
            assertEquals(CheckoutState.COMPLETED, completed.getState());
            assertEquals(completed.getOrderCode(), finalizer.markFailed(id, "Không được sửa kết quả").getOrderCode());
            assertThrows(IllegalStateException.class,
                    () -> transactions.execute(status -> finalizer.finalizeAccepted(id, accepted)));
            transactions.executeWithoutResult(status -> {
                var order = entityManager.find(ToolStoreOrder.class, completed.getOrderId());
                assertNotNull(order);
                assertTrue(order.isCompleted());
                assertEquals(250_000, order.getTotal().getNumber().longValueExact());
                assertEquals(product.getSku(), order.getLineDetails().getFirst().getSku());
                assertEquals(125_000, order.getLineDetails().getFirst().getUnitPriceVnd());
                assertEquals("Nhân viên kiểm thử", order.getSellerNameSnapshot());
                assertEquals(3, inventory.findByProductIdentifier(product.getId()).orElseThrow()
                        .getQuantity().getAmount().intValueExact());
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(completed.getOrderCode(), attempt.getResult().getOrderCode());
                assertTrue(carts.findById(attempt.getCartId()).orElseThrow().lines().isEmpty());
            });
        }
    }

    private ToolProduct saleProduct() {
        return transactions.execute(status -> {
            var created = catalog.save(new ToolProduct("SALE-" + UUID.randomUUID(), "Kìm kiểm thử",
                    125_000, "Kìm", "Cái", "Fixture", "fixture.png", null, null, null, Map.of(),
                    ProductStatus.ACTIVE));
            inventoryAccess.initializeStock(created);
            var item = inventory.findByProductIdentifier(created.getId()).orElseThrow();
            inventory.save(item.increaseQuantity(Quantity.of(5)));
            productFixtures.add(created.getId());
            return created;
        });
    }

    @Test
    void persistedAcceptanceUsesFreshNameUnderAccountLockAfterLogout() throws Exception {
        var staff = register();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            var accepted = acceptInRealSession(browser, id);
            assertEquals(staff.getId(), accepted.id());

            // T1 đã commit, phiên kết thúc trước khi T2 chạy.
            browser.logout();
            transactions.executeWithoutResult(status -> {
                profiles.lockById(staff.getId()).orElseThrow();
                jdbc.update("UPDATE account_profile SET full_name = ? WHERE account_id = ?",
                        "Họ tên hiện hành", staff.getId().toString());
            });

            assertThrows(IllegalTransactionStateException.class, () -> finalizer.lockAcceptedCheckout(id, accepted));
            transactions.executeWithoutResult(status -> {
                var locked = finalizer.lockAcceptedCheckout(id, accepted);
                assertNotSame(accepted, locked.seller());
                assertEquals("Họ tên hiện hành", locked.seller().fullName());
                assertEquals("Tên cũ", accepted.fullName());
                assertEquals(staff.getId(), locked.seller().id());
                assertEquals(CheckoutState.PROCESSING, locked.attempt().getState());
                assertEquals(id, locked.attempt().getAttemptId());
                assertEquals(locked.cart().getCartId(), locked.attempt().getCartId());
                assertEquals(1, locked.cart().getVersion());
                assertEquals(250_000L, locked.attempt().getTotalVnd());
            });
        }
    }

    @Test
    void interruptedT2RollsBackTentativeCartWriteAndKeepsAcceptedAttemptForReconciliation() throws Exception {
        var staff = register();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            var accepted = acceptInRealSession(browser, id);
            browser.logout();

            // Kiểm chứng ranh giới rollback thật trên MySQL, chưa ghi Order/tồn trong fixture này.
            assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
                var locked = finalizer.lockAcceptedCheckout(id, accepted);
                locked.cart().clear();
                carts.save(locked.cart());
                entityManager.flush();
                throw new IllegalStateException("Lỗi kỹ thuật sau khi ghi giỏ");
            }));
            assertStateAndCart(id, CheckoutState.PROCESSING);

            // Đọc lại ở transaction mới: không suy diễn FAILED, không tự chạy lại T2.
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(accepted.securityVersion(), attempt.getAcceptedSecurityVersion());
                assertEquals(id, attempts.findActive(attempt.getCartId()).orElseThrow().getAttemptId());
            });
        }
    }

    @Test
    void rejectsMismatchedHandoffRevokedSecurityVersionAndChangedCart() throws Exception {
        var staff = register();
        var other = register();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            var accepted = acceptInRealSession(browser, id);
            var wrongOwner = new AccountContext(other.getId(), null, AccountRoles.STAFF,
                    accepted.securityVersion(), false);
            var wrongVersion = new AccountContext(staff.getId(), null, AccountRoles.STAFF,
                    accepted.securityVersion() + 1, false);
            assertThrows(AccessDeniedException.class,
                    () -> transactions.executeWithoutResult(status -> finalizer.lockAcceptedCheckout(id, wrongOwner)));
            assertThrows(AccessDeniedException.class,
                    () -> transactions.executeWithoutResult(status -> finalizer.lockAcceptedCheckout(id, wrongVersion)));
            browser.logout();

            // Cố ý làm lệch version giỏ trong fixture để kiểm guard T2.
            transactions.executeWithoutResult(status -> {
                profiles.lockById(staff.getId()).orElseThrow();
                var cart = carts.lockByOwner(staff.getId()).orElseThrow();
                cart.put(cart.lines().getFirst());
                carts.save(cart);
            });
            assertThrows(IllegalStateException.class,
                    () -> transactions.executeWithoutResult(status -> finalizer.lockAcceptedCheckout(id, accepted)));

            transactions.executeWithoutResult(status -> {
                profiles.lockById(staff.getId()).orElseThrow();
                jdbc.update("UPDATE account_profile SET security_version = security_version + 1 WHERE account_id = ?",
                        staff.getId().toString());
            });
            assertThrows(AccessDeniedException.class,
                    () -> transactions.executeWithoutResult(status -> finalizer.lockAcceptedCheckout(id, accepted)));

            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.PROCESSING, attempt.getState());
                assertNull(attempt.getResult());
                assertEquals(2, carts.findById(attempt.getCartId()).orElseThrow().getVersion());
            });
        }
    }

    @Test
    void ownerLockEndsOpenAndUnlockDoesNotRestoreOldAttempt() throws Exception {
        var owner = register(AccountRoles.OWNER);
        var staff = register();
        try (var admin = new CartSaleBrowser(port); var browser = new CartSaleBrowser(port);
                var next = new CartSaleBrowser(port)) {
            admin.login(owner.getUsername(), PASSWORD);
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            var path = "/account/" + staff.getId();

            // ACC thực sự vô hiệu phiên sau commit, callback SALE phải kết thúc OPEN.
            assertEquals(302, admin.postForm(path + "/lock", Map.of()).statusCode());
            assertFalse(users.get(staff.getId()).orElseThrow().isEnabled());
            assertEquals(302, browser.get("/account/password").statusCode());
            assertStateAndCart(id, CheckoutState.ENDED);

            assertEquals(302, admin.postForm(path + "/unlock", Map.of()).statusCode());
            next.login(staff.getUsername(), PASSWORD);
            assertEquals(200, next.get("/account/password").statusCode());
            assertStateAndCart(id, CheckoutState.ENDED);
        }
    }

    @Test
    void ownerResetAndTemporaryPasswordChangeDoNotCancelProcessingButRevokeT2Context() throws Exception {
        var owner = register(AccountRoles.OWNER);
        var staff = register();
        try (var admin = new CartSaleBrowser(port); var browser = new CartSaleBrowser(port);
                var next = new CartSaleBrowser(port)) {
            admin.login(owner.getUsername(), PASSWORD);
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            var accepted = acceptInRealSession(browser, id);
            var path = "/account/" + staff.getId() + "/reset";

            // Dùng nghiệp vụ ACC-05 thật thay vì sửa trực tiếp security_version trong DB.
            var reset = admin.postForm(path, Map.of());
            assertEquals(200, reset.statusCode());
            var credential = Pattern.compile("id=\"temporary-credential\"[^>]*value=\"([^\"]+)\"")
                    .matcher(reset.body());
            assertTrue(credential.find(), "Thiếu thông tin mật khẩu tạm trong form kiểm thử");
            String temporary = credential.group(1);
            assertTrue(profiles.findById(staff.getId()).orElseThrow().mustChangePassword());
            assertEquals(302, browser.get("/account/password").statusCode());
            assertStateAndCart(id, CheckoutState.PROCESSING);
            assertThrows(AccessDeniedException.class,
                    () -> transactions.executeWithoutResult(status -> finalizer.lockAcceptedCheckout(id, accepted)));

            next.login(staff.getUsername(), temporary);
            String replacement = "local-sale-password-changed";
            assertEquals(302, next.postForm("/account/password", Map.of(
                    "current", temporary, "newPassword", replacement, "confirmation", replacement)).statusCode());
            var profile = profiles.findById(staff.getId()).orElseThrow();
            assertFalse(profile.mustChangePassword());
            assertTrue(profile.securityVersion() > accepted.securityVersion());
            assertThrows(AccessDeniedException.class,
                    () -> transactions.executeWithoutResult(status -> finalizer.lockAcceptedCheckout(id, accepted)));
            assertStateAndCart(id, CheckoutState.PROCESSING);
        }
    }

    private void assertStateAndCart(UUID id, CheckoutState expected) {
        transactions.executeWithoutResult(status -> {
            var attempt = attempts.findById(id).orElseThrow();
            assertEquals(expected, attempt.getState());
            assertNull(attempt.getResult());
            assertEquals(expected == CheckoutState.PROCESSING, attempt.getPayment() != null);
            var cart = carts.findById(attempt.getCartId()).orElseThrow();
            assertEquals(1, cart.getVersion());
            assertEquals(2, cart.lines().getFirst().getQuantity());
            assertEquals(125_000L, cart.lines().getFirst().getLastSeenUnitPriceVnd());
        });
    }

    private UserAccount register() {
        return register(AccountRoles.STAFF);
    }

    private UserAccount register(Role role) {
        String unique = UUID.randomUUID().toString();
        return transactions.execute(status -> {
            var account = users.create("handoff-" + unique, UnencryptedPassword.of(PASSWORD),
                    unique + "@fixture.test", role);
            accounts.add(account.getId());
            profiles.save(AccountProfileFixtures.profile(account, unique, false));
            return account;
        });
    }

    private UUID open(UserAccount staff, String sessionId) {
        return open(staff, sessionId, ProductIdentifier.of(UUID.randomUUID().toString()), "SKU-HANDOFF");
    }

    private UUID open(UserAccount staff, String sessionId, ProductIdentifier product, String sku) {
        return transactions.execute(status -> {
            var cart = new StaffCart(staff.getId());
            cart.put(new CartLine(product, sku, 2, 125_000));
            carts.save(cart);
            var attempt = new CheckoutAttempt(cart.getCartId(), staff.getId(), sessionId, UUID.randomUUID(),
                    Instant.parse("2026-12-31T16:59:59Z"), cart.getVersion(),
                    List.of(new CheckoutLine(product, sku, 2, 125_000)));
            attempt.selectMethod(PaymentKind.CASH);
            attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(300_000, 50_000)));
            attempts.save(attempt);
            attemptIds.add(attempt.getAttemptId());
            return attempt.getAttemptId();
        });
    }

    @Test
    void concurrentConfirmAcceptsExactlyOneAndReplayAfterLoginDoesNotStartAnotherT2() throws Exception {
        var staff = register();
        try (var browser = new CartSaleBrowser(port); var next = new CartSaleBrowser(port);
                var pool = Executors.newFixedThreadPool(2)) {
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            UUID page = pageOf(id);
            // CSRF sinh lười sau đăng nhập: dùng cùng token đã khởi tạo trước
            // để cạnh tranh đúng ở T1, không cạnh tranh lúc sinh token GET.
            String token = browser.formToken("/account/password");
            var fields = Map.of("testAccept", id.toString(), "testPage", page.toString());
            var start = new CountDownLatch(1);
            var first = pool.submit(() -> {
                start.await();
                return browser.postForm("/account/password", fields, token);
            });
            var second = pool.submit(() -> {
                start.await();
                return browser.postForm("/account/password", fields, token);
            });
            start.countDown();
            var a = first.get(40, TimeUnit.SECONDS);
            var b = second.get(40, TimeUnit.SECONDS);
            assertEquals(204, a.statusCode(), () -> "POST A: " + a.headers().firstValue("X-Test-T1-Probe"));
            assertEquals(204, b.statusCode(), () -> "POST B: " + b.headers().firstValue("X-Test-T1-Probe"));
            assertEquals("PROCESSING", a.headers().firstValue(CHECKOUT_STATE).orElseThrow());
            assertEquals("PROCESSING", b.headers().firstValue(CHECKOUT_STATE).orElseThrow());
            assertEquals(List.of("false", "true"), java.util.stream.Stream.of(a, b)
                    .map(response -> response.headers().firstValue(FIRST_ACCEPTED).orElseThrow())
                    .sorted().toList());
            assertStateAndCart(id, CheckoutState.PROCESSING);

            browser.logout();
            next.login(staff.getUsername(), PASSWORD);
            var replay = confirm(next, id, UUID.randomUUID());
            assertEquals(204, replay.statusCode());
            assertEquals("false", replay.headers().firstValue(FIRST_ACCEPTED).orElseThrow());
            assertEquals("PROCESSING", replay.headers().firstValue(CHECKOUT_STATE).orElseThrow());
            assertStateAndCart(id, CheckoutState.PROCESSING);
        }
    }

    @Test
    void firstAcceptanceRejectsOtherOwnerWrongPageAndWrongSession() throws Exception {
        var staff = register();
        var other = register();
        try (var browser = new CartSaleBrowser(port); var foreign = new CartSaleBrowser(port);
                var next = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            UUID page = pageOf(id);
            foreign.login(other.getUsername(), PASSWORD);
            next.login(staff.getUsername(), PASSWORD);
            assertEquals(403, confirm(foreign, id, page).statusCode());
            assertEquals(403, confirm(browser, id, UUID.randomUUID()).statusCode());
            assertEquals(403, confirm(next, id, page).statusCode());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.OPEN, attempt.getState());
                assertNull(attempt.getAcceptedSecurityVersion());
                assertNotNull(attempt.getPayment());
            });
            acceptInRealSession(browser, id);
            assertStateAndCart(id, CheckoutState.PROCESSING);
        }
    }

    @Test
    void firstAcceptanceRejectsMissingPaymentAndChangedCartWithoutConsumingAttempt() throws Exception {
        var staff = register();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            UUID id = open(staff, browser.sessionId());
            UUID page = pageOf(id);
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.lockById(id);
                attempt.selectMethod(PaymentKind.BANK_TRANSFER);
                attempts.save(attempt);
            });
            assertEquals(409, confirm(browser, id, page).statusCode());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.lockById(id);
                assertEquals(CheckoutState.OPEN, attempt.getState());
                assertNull(attempt.getAcceptedSecurityVersion());
                attempt.selectMethod(PaymentKind.CASH);
                attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(300_000, 50_000)));
                attempts.save(attempt);
            });
            transactions.executeWithoutResult(status -> {
                var cart = carts.lockByOwner(staff.getId()).orElseThrow();
                cart.put(cart.lines().getFirst());
                carts.save(cart);
            });
            assertEquals(409, confirm(browser, id, page).statusCode());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.OPEN, attempt.getState());
                assertNull(attempt.getAcceptedSecurityVersion());
                assertNull(attempt.getResult());
                assertEquals(2, carts.findById(attempt.getCartId()).orElseThrow().getVersion());
            });
        }
    }

    private UUID pageOf(UUID id) {
        return transactions.execute(status -> attempts.findById(id).orElseThrow().getPageId());
    }

    private HttpResponse<String> confirm(CartSaleBrowser browser, UUID id, UUID page) throws Exception {
        return browser.postForm("/account/password", Map.of("testAccept", id.toString(), "testPage", page.toString()));
    }

    private AccountContext acceptInRealSession(CartSaleBrowser browser, UUID id) throws Exception {
        var result = confirm(browser, id, pageOf(id));
        assertEquals(204, result.statusCode());
        assertEquals("true", result.headers().firstValue(FIRST_ACCEPTED).orElseThrow());
        return transactions.execute(status -> {
            var attempt = attempts.findById(id).orElseThrow();
            assertEquals(CheckoutState.PROCESSING, attempt.getState());
            assertNotNull(attempt.getAcceptedSecurityVersion());
            return new AccountContext(attempt.getOwnerId(), "Tên cũ", AccountRoles.STAFF,
                    attempt.getAcceptedSecurityVersion(), false);
        });
    }

    // Adapter HTTP chỉ trong test: gọi T1 production qua Spring proxy với ACC/session/CSRF thật.
    // Không đăng ký endpoint xác nhận khi T2 chưa đủ dependency.
    @TestConfiguration(proxyBeanMethods = false)
    static class T1Probe {

        @Bean
        WebMvcConfigurer t1Probe(AccountAccessService access, CheckoutService checkout) {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                        @Override
                        public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                                Object handler) {
                            String id = request.getParameter("testAccept");
                            if (!"POST".equals(request.getMethod()) || id == null) return true;
                            response.setHeader("X-Test-T1-Probe", "entered");
                            try {
                                var current = access.requireRole(AccountRoles.STAFF);
                                var page = new CheckoutPage(request.getSession(false).getId(),
                                        UUID.fromString(request.getParameter("testPage")));
                                var accepted = checkout.acceptForFinalization(current, page, UUID.fromString(id));
                                if (accepted.acceptedContext() != null) {
                                    assertNotSame(current, accepted.acceptedContext());
                                    assertEquals(current.id(), accepted.acceptedContext().id());
                                    assertEquals(current.securityVersion(), accepted.acceptedContext().securityVersion());
                                    assertEquals(current.fullName(), accepted.acceptedContext().fullName());
                                }
                                response.setHeader(FIRST_ACCEPTED, Boolean.toString(accepted.acceptedContext() != null));
                                response.setHeader(CHECKOUT_STATE, accepted.result().getState().name());
                                response.setStatus(204);
                            } catch (AccessDeniedException ex) {
                                response.setStatus(403);
                            } catch (IllegalStateException ex) {
                                response.setStatus(409);
                            }
                            return false;
                        }
                    }).addPathPatterns("/account/password");
                }
            };
        }
    }
}

