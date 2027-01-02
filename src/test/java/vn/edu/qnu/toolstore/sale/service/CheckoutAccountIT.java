package vn.edu.qnu.toolstore.sale.service;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.SessionLifecycleService;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.cart.support.CartSaleBrowser;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutPage;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.domain.PaymentCommand;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.sale.repository.CheckoutAttemptRepository;
import vn.edu.qnu.toolstore.sale.service.payment.SimulationResult;
import vn.edu.qnu.toolstore.sale.service.payment.TransferSimulator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import({TestDatabaseGuard.class, CheckoutAccountIT.Probe.class})
class CheckoutAccountIT {

    private static final String PASSWORD = "local-checkout-fixture";
    private static final String RESULT_REQUEST = "X-Test-Checkout-Result";
    private static final String RESULT_STATE = "X-Test-Checkout-State";
    private static final String RESULT_ORDER = "X-Test-Checkout-Order";
    private final List<UserAccountIdentifier> accounts = new ArrayList<>();
    private final List<UUID> attemptIds = new ArrayList<>();

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManager entityManager;
    @Autowired StaffCartRepository carts;
    @Autowired CheckoutAttemptRepository attempts;
    @Autowired SessionLifecycleService sessions;
    @Autowired CheckoutService checkout;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void requireDedicatedSchema() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
    }

    @AfterEach
    void cleanFixtures() {
        transactions.executeWithoutResult(status -> {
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
        });
    }

    @Test
    void cashRetryAndMethodChangeKeepConfirmedSnapshotAndCart() throws Exception {
        var staff = register(AccountRoles.STAFF);
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId());
            var page = transactions.execute(status -> attempts.findById(id).orElseThrow().getPageId());

            var shortCash = browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", page.toString(), "testCash", "200000"));
            assertEquals(204, shortCash.statusCode());
            assertEquals("50000", shortCash.headers().firstValue("X-Test-Shortfall").orElseThrow());
            assertEquals("250000", shortCash.headers().firstValue("X-Test-Total").orElseThrow());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.OPEN, attempt.getState());
                assertNull(attempt.getPayment());
                assertEquals(PaymentKind.CASH, attempt.getSelectedMethod());
            });

            var invalid = browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", page.toString(), "testCash", "-1"));
            assertEquals(204, invalid.statusCode());
            assertTrue(invalid.headers().firstValue("X-Test-Shortfall").isEmpty());
            var exact = browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", page.toString(), "testCash", "250000"));
            assertEquals(204, exact.statusCode());
            assertEquals("0", exact.headers().firstValue("X-Test-Change").orElseThrow());

            var switched = browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", page.toString(), "testMethod", "BANK_TRANSFER"));
            assertEquals(204, switched.statusCode());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                var cart = carts.findById(attempt.getCartId()).orElseThrow();
                assertEquals(PaymentKind.BANK_TRANSFER, attempt.getSelectedMethod());
                assertNull(attempt.getPayment());
                assertEquals(Instant.parse("2026-12-31T16:59:59Z"), attempt.getConfirmedAt());
                assertEquals(250_000L, attempt.getTotalVnd());
                assertEquals(1, cart.getVersion());
                assertEquals(125_000L, cart.lines().getFirst().getLastSeenUnitPriceVnd());
                assertEquals(2, cart.lines().getFirst().getQuantity());
            });

            // Simulator thật sinh mã phía server; lượt vẫn OPEN và chưa ghi đơn.
            var transfer = Map.of("testPay", id.toString(), "testPage", page.toString(), "testTransfer", "true");
            assertEquals(204, browser.postForm("/account/password", transfer).statusCode());
            var code = transactions.execute(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(PaymentKind.BANK_TRANSFER, attempt.getPayment().getMethod());
                assertNull(attempt.getPayment().getCashGivenVnd());
                assertNull(attempt.getPayment().getChangeVnd());
                assertTrue(attempt.getPayment().getTransferCode().matches("MP-[0-9a-f-]{36}"));
                assertEquals(Instant.parse("2026-12-31T16:59:59Z"), attempt.getConfirmedAt());
                assertEquals(125_000L, attempt.lines().getFirst().getUnitPriceVnd());
                return attempt.getPayment().getTransferCode();
            });
            assertAttempt(id, CheckoutState.OPEN, true);
            assertEquals(204, browser.postForm("/account/password", transfer).statusCode());
            transactions.executeWithoutResult(status -> assertEquals(code,
                    attempts.findById(id).orElseThrow().getPayment().getTransferCode()));
            // Đổi lại tiền mặt phải xóa mã chuyển khoản và giữ snapshot.
            assertEquals(204, browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", page.toString(), "testMethod", "CASH")).statusCode());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertNull(attempt.getPayment());
                assertEquals(PaymentKind.CASH, attempt.getSelectedMethod());
                assertEquals(250_000L, attempt.getTotalVnd());
            });
        }
    }

    @Test
    void transferTechnicalFailureKeepsOpenAndCart() throws Exception {
        assertTransferFailure("technical", 409, CheckoutState.OPEN, PaymentKind.BANK_TRANSFER);
    }

    @Test
    void transferRejectedEndsAttemptWithoutChangingCart() throws Exception {
        assertTransferFailure("rejected", 204, CheckoutState.ENDED, null);
    }

    @Test
    void transferWrongAmountEndsAttemptWithoutChangingCart() throws Exception {
        assertTransferFailure("wrong-amount", 204, CheckoutState.ENDED, null);
    }

    private void assertTransferFailure(String scenario, int statusCode, CheckoutState state,
            PaymentKind selectedMethod) throws Exception {
        var staff = register(AccountRoles.STAFF);
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId());
            var page = transactions.execute(status -> attempts.findById(id).orElseThrow().getPageId());
            assertEquals(204, browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", page.toString(), "testMethod", "BANK_TRANSFER")).statusCode());
            assertEquals(statusCode, browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", page.toString(), "testTransfer", "true",
                    "testSimulation", scenario)).statusCode());
            transactions.executeWithoutResult(tx -> {
                var attempt = attempts.findById(id).orElseThrow();
                var cart = carts.findById(attempt.getCartId()).orElseThrow();
                assertEquals(state, attempt.getState());
                assertEquals(selectedMethod, attempt.getSelectedMethod());
                assertNull(attempt.getPayment());
                assertNull(attempt.getResult());
                assertEquals(Instant.parse("2026-12-31T16:59:59Z"), attempt.getConfirmedAt());
                assertEquals(250_000L, attempt.getTotalVnd());
                assertEquals(1, cart.getVersion());
                assertEquals(2, cart.lines().getFirst().getQuantity());
                assertEquals(125_000L, cart.lines().getFirst().getLastSeenUnitPriceVnd());
            });
        }
    }

    @Test
    void paymentCannotChangeAcceptedCheckoutOrCrossPageOrSession() throws Exception {
        var staff = register(AccountRoles.STAFF);
        try (var browser = new CartSaleBrowser(port); var otherSession = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            otherSession.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId());
            var page = transactions.execute(status -> attempts.findById(id).orElseThrow().getPageId());
            var command = Map.of("testPay", id.toString(), "testPage", page.toString(), "testCash", "999999");
            assertEquals(403, otherSession.postForm("/account/password", command).statusCode());
            assertEquals(403, browser.postForm("/account/password", Map.of(
                    "testPay", id.toString(), "testPage", UUID.randomUUID().toString(),
                    "testCash", "999999")).statusCode());
            acceptFixture(staff, id);
            assertEquals(409, browser.postForm("/account/password", command).statusCode());
            assertAttempt(id, CheckoutState.PROCESSING, true);
            transactions.executeWithoutResult(status ->
                    assertEquals(300_000L, attempts.findById(id).orElseThrow().getPayment().getCashGivenVnd()));
        }
    }

    @Test
    void explicitEndRequiresMatchingOwnerSessionAndPageAndPreservesCart() throws Exception {
        var staff = register(AccountRoles.STAFF);
        var stranger = register(AccountRoles.STAFF);
        try (var browser = new CartSaleBrowser(port); var second = new CartSaleBrowser(port);
                var outsider = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            second.login(staff.getUsername(), PASSWORD);
            outsider.login(stranger.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId());
            var page = transactions.execute(status -> attempts.findById(id).orElseThrow().getPageId());
            var command = Map.of("testEnd", id.toString(), "testPage", page.toString());
            assertEquals(403, outsider.postForm("/account/password", command).statusCode());
            assertEquals(403, second.postForm("/account/password", command).statusCode());
            assertEquals(403, browser.postForm("/account/password", Map.of(
                    "testEnd", id.toString(), "testPage", UUID.randomUUID().toString())).statusCode());
            assertAttempt(id, CheckoutState.OPEN, true);

            assertEquals(204, browser.postForm("/account/password", command).statusCode());
            assertAttempt(id, CheckoutState.ENDED, false);
            assertEquals(409, browser.postForm("/account/password", command).statusCode());
            assertAttempt(id, CheckoutState.ENDED, false);
        }
    }

    @Test
    void explicitEndCannotCancelAcceptedCheckout() throws Exception {
        var staff = register(AccountRoles.STAFF);
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId());
            var page = transactions.execute(status -> attempts.findById(id).orElseThrow().getPageId());
            acceptFixture(staff, id);
            assertEquals(409, browser.postForm("/account/password", Map.of(
                    "testEnd", id.toString(), "testPage", page.toString())).statusCode());
            assertAttempt(id, CheckoutState.PROCESSING, true);
        }
    }

    @Test
    void realLogoutEndsOnlyMatchingOpenAndDoesNotChangeCart() throws Exception {
        var staff = register(AccountRoles.STAFF);
        var another = register(AccountRoles.STAFF);
        try (var browser = new CartSaleBrowser(port); var other = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            other.login(another.getUsername(), PASSWORD);
            String oldSession = browser.sessionId();
            var id = open(staff, oldSession);
            var otherId = open(another, other.sessionId());
            browser.logout();
            assertAttempt(id, CheckoutState.ENDED, false);
            assertAttempt(otherId, CheckoutState.OPEN, true);
            // Gọi callback lặp vẫn không sửa giỏ hoặc lượt khác.
            sessions.onSessionEnded(oldSession);
            assertAttempt(id, CheckoutState.ENDED, false);
            assertAttempt(otherId, CheckoutState.OPEN, true);
        }
    }

    @Test
    void processingSurvivesLogoutAndOnlyOwnerCanReadResultInNewSession() throws Exception {
        var staff = register(AccountRoles.STAFF);
        var stranger = register(AccountRoles.STAFF);
        var manager = register(AccountRoles.MANAGER);
        try (var browser = new CartSaleBrowser(port); var next = new CartSaleBrowser(port);
                var outsider = new CartSaleBrowser(port); var managerBrowser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId());
            acceptFixture(staff, id);
            browser.logout();
            assertAttempt(id, CheckoutState.PROCESSING, true);

            next.login(staff.getUsername(), PASSWORD);
            var result = next.probe(RESULT_REQUEST, id.toString());
            assertEquals(200, result.statusCode());
            assertEquals("PROCESSING", result.headers().firstValue(RESULT_STATE).orElseThrow());
            assertTrue(result.headers().firstValue(RESULT_ORDER).isEmpty());

            // Fixture mô phỏng kết quả T2 đã lưu, không tạo đơn hoặc giảm tồn trong ca này.
            String code = "DH-TEST0001";
            transactions.executeWithoutResult(status -> {
                carts.lockByOwner(staff.getId()).orElseThrow();
                var locked = attempts.lockById(id);
                locked.complete(vn.edu.qnu.toolstore.sale.domain.SaleResult.completed(id,
                        org.salespointframework.order.Order.OrderIdentifier.of(UUID.randomUUID().toString()), code));
                attempts.save(locked);
            });
            var completed = next.probe(RESULT_REQUEST, id.toString());
            assertEquals(200, completed.statusCode());
            assertEquals("COMPLETED", completed.headers().firstValue(RESULT_STATE).orElseThrow());
            assertEquals(code, completed.headers().firstValue(RESULT_ORDER).orElseThrow());

            outsider.login(stranger.getUsername(), PASSWORD);
            assertEquals(403, outsider.probe(RESULT_REQUEST, id.toString()).statusCode());
            assertEquals(403, outsider.probe(RESULT_REQUEST, UUID.randomUUID().toString()).statusCode());
            managerBrowser.login(manager.getUsername(), PASSWORD);
            assertEquals(403, managerBrowser.probe(RESULT_REQUEST, id.toString()).statusCode());
            var denied = outsider.probe(RESULT_REQUEST, id.toString());
            assertTrue(denied.headers().firstValue(RESULT_STATE).isEmpty());
            assertTrue(denied.headers().firstValue(RESULT_ORDER).isEmpty());
        }
    }

    @Test
    void callbackRacingWithAcceptanceCannotEndProcessing() throws Exception {
        var staff = register(AccountRoles.STAFF);
        try (var browser = new CartSaleBrowser(port); var pool = Executors.newFixedThreadPool(2)) {
            browser.login(staff.getUsername(), PASSWORD);
            String session = browser.sessionId();
            var id = open(staff, session);
            var locked = new CountDownLatch(1);
            var callbackStarted = new CountDownLatch(1);
            // T1 fixture giữ khóa giỏ/lượt trong khi callback cạnh tranh.
            var first = pool.submit(() -> transactions.executeWithoutResult(status -> {
                profiles.lockById(staff.getId()).orElseThrow();
                carts.lockByOwner(staff.getId()).orElseThrow();
                var attempt = attempts.lockById(id);
                locked.countDown();
                await(callbackStarted);
                attempt.accept(0);
                attempts.save(attempt);
            }));
            var second = pool.submit(() -> {
                await(locked);
                callbackStarted.countDown();
                checkout.endOpenForSession(session);
            });
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
            assertAttempt(id, CheckoutState.PROCESSING, true);
        }
    }

    private UserAccount register(Role role) {
        String unique = UUID.randomUUID().toString();
        return transactions.execute(status -> {
            var account = users.create("checkout-" + unique, UnencryptedPassword.of(PASSWORD),
                    unique + "@fixture.test", role);
            accounts.add(account.getId());
            profiles.save(AccountProfileFixtures.profile(account, unique, false));
            return account;
        });
    }

    // Tạo snapshot fixture tại ranh giới đã xác nhận tổng; không thay PRD/INV bằng bean giả.
    private UUID open(UserAccount staff, String session) {
        return transactions.execute(status -> {
            var cart = new StaffCart(staff.getId());
            var product = ProductIdentifier.of(UUID.randomUUID().toString());
            cart.put(new CartLine(product, "SKU", 2, 125_000));
            carts.save(cart);
            var attempt = new CheckoutAttempt(cart.getCartId(), staff.getId(), session, UUID.randomUUID(),
                    Instant.parse("2026-12-31T16:59:59Z"), cart.getVersion(),
                    List.of(new CheckoutLine(product, "SKU", 2, 125_000)));
            attempt.selectMethod(PaymentKind.CASH);
            attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(300_000, 50_000)));
            attempts.save(attempt);
            attemptIds.add(attempt.getAttemptId());
            return attempt.getAttemptId();
        });
    }

    private void acceptFixture(UserAccount owner, UUID id) {
        transactions.executeWithoutResult(status -> {
            profiles.lockById(owner.getId()).orElseThrow();
            carts.lockByOwner(owner.getId()).orElseThrow();
            var attempt = attempts.lockById(id);
            attempt.accept(0);
            attempts.save(attempt);
        });
    }

    private void assertAttempt(UUID id, CheckoutState expected, boolean withPayment) {
        transactions.executeWithoutResult(status -> {
            var attempt = attempts.findById(id).orElseThrow();
            var cart = carts.findById(attempt.getCartId()).orElseThrow();
            assertEquals(expected, attempt.getState());
            assertEquals(withPayment, attempt.getPayment() != null);
            assertEquals(withPayment, attempt.getSelectedMethod() != null);
            assertEquals(250_000L, attempt.getTotalVnd());
            assertNull(attempt.getResult());
            assertEquals(1, cart.getVersion());
            assertEquals(2, cart.lines().getFirst().getQuantity());
            assertEquals(125_000L, cart.lines().getFirst().getLastSeenUnitPriceVnd());
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS), "Không đồng bộ được hai transaction");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Probe {

        // Chỉ fixture này mô phỏng lỗi có chủ đích; trường hợp thường gọi bean production.
        @Bean
        @Primary
        TransferSimulator fixtureTransferSimulator(@Qualifier("simulatedBankTransfer") TransferSimulator actual) {
            return new TransferSimulator() {
                @Override
                public SimulationResult simulate(long totalVnd) {
                    var attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
                    var scenario = attrs.getRequest().getParameter("testSimulation");
                    if ("technical".equals(scenario)) {
                        throw new IllegalStateException("Simulator không sẵn sàng (fixture)");
                    }
                    if ("rejected".equals(scenario)) return new SimulationResult(false, totalVnd, "fixture-rejected");
                    if ("wrong-amount".equals(scenario)) return new SimulationResult(true, totalVnd - 1, "fixture-wrong");
                    return actual.simulate(totalVnd);
                }
            };
        }

        @Bean
        WebMvcConfigurer checkoutProbe(AccountAccessService access, CheckoutService checkout) {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                        @Override
                        public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                                Object handler) throws Exception {
                            // Chỉ probe test nhận lệnh POST có CSRF; không mở route production.
                            if ("POST".equals(request.getMethod()) && request.getParameter("testEnd") != null) {
                                try {
                                    var context = access.requireRole(AccountRoles.STAFF);
                                    var page = new CheckoutPage(request.getSession(false).getId(),
                                            UUID.fromString(request.getParameter("testPage")));
                                    checkout.end(context, page, UUID.fromString(request.getParameter("testEnd")));
                                    response.setStatus(204);
                                } catch (AccessDeniedException ex) {
                                    response.sendError(403);
                                } catch (IllegalStateException ex) {
                                    response.sendError(409);
                                }
                                return false;
                            }
                            if ("POST".equals(request.getMethod()) && request.getParameter("testPay") != null) {
                                try {
                                    var context = access.requireRole(AccountRoles.STAFF);
                                    var page = new CheckoutPage(request.getSession(false).getId(),
                                            UUID.fromString(request.getParameter("testPage")));
                                    var attemptId = UUID.fromString(request.getParameter("testPay"));
                                    var selected = request.getParameter("testMethod");
                                    var cmd = selected != null
                                            ? PaymentCommand.select(attemptId, PaymentKind.valueOf(selected))
                                            : PaymentCommand.submit(attemptId,
                                                    request.getParameter("testTransfer") != null
                                                            ? PaymentInput.transfer()
                                                            : PaymentInput.cash(request.getParameter("testCash")));
                                    var view = checkout.payment(context, page, cmd);
                                    response.setHeader("X-Test-Total", Long.toString(view.totalVnd()));
                                    if (view.shortfallVnd() != null) {
                                        response.setHeader("X-Test-Shortfall", view.shortfallVnd().toString());
                                    }
                                    if (view.payment() != null && view.payment().getChangeVnd() != null) {
                                        response.setHeader("X-Test-Change", view.payment().getChangeVnd().toString());
                                    }
                                    response.setStatus(204);
                                } catch (AccessDeniedException ex) {
                                    response.sendError(403);
                                } catch (IllegalStateException ex) {
                                    response.sendError(409);
                                }
                                return false;
                            }
                            String id = request.getHeader(RESULT_REQUEST);
                            if (id == null) return true;
                            try {
                                var context = access.requireRole(AccountRoles.STAFF);
                                var result = checkout.result(context, UUID.fromString(id));
                                response.setHeader(RESULT_STATE, result.getState().name());
                                if (result.getOrderCode() != null) {
                                    response.setHeader(RESULT_ORDER, result.getOrderCode());
                                }
                                return true;
                            } catch (AccessDeniedException ex) {
                                response.sendError(403);
                                return false;
                            }
                        }
                    }).addPathPatterns("/account/password");
                }
            };
        }
    }
}


