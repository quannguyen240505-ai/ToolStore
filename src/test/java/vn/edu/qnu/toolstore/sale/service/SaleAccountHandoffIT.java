package vn.edu.qnu.toolstore.sale.service;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.cart.support.CartSaleBrowser;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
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
    private static final String ACCEPT_REQUEST = "X-Test-Accept-Checkout";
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

    private UserAccount register() {
        String unique = UUID.randomUUID().toString();
        return transactions.execute(status -> {
            var account = users.create("handoff-" + unique, UnencryptedPassword.of(PASSWORD),
                    unique + "@fixture.test", AccountRoles.STAFF);
            accounts.add(account.getId());
            profiles.save(AccountProfileFixtures.profile(account, unique, false));
            return account;
        });
    }

    private UUID open(UserAccount staff, String sessionId) {
        return transactions.execute(status -> {
            var cart = new StaffCart(staff.getId());
            var product = ProductIdentifier.of(UUID.randomUUID().toString());
            cart.put(new CartLine(product, "SKU-HANDOFF", 2, 125_000));
            carts.save(cart);
            var attempt = new CheckoutAttempt(cart.getCartId(), staff.getId(), sessionId, UUID.randomUUID(),
                    Instant.parse("2026-12-31T16:59:59Z"), cart.getVersion(),
                    List.of(new CheckoutLine(product, "SKU-HANDOFF", 2, 125_000)));
            attempt.selectMethod(PaymentKind.CASH);
            attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(300_000, 50_000)));
            attempts.save(attempt);
            attemptIds.add(attempt.getAttemptId());
            return attempt.getAttemptId();
        });
    }

    private AccountContext acceptInRealSession(CartSaleBrowser browser, UUID id) throws Exception {
        var result = browser.probe(ACCEPT_REQUEST, id.toString());
        assertEquals(200, result.statusCode());
        return transactions.execute(status -> {
            var attempt = attempts.findById(id).orElseThrow();
            assertEquals(CheckoutState.PROCESSING, attempt.getState());
            assertNotNull(attempt.getAcceptedSecurityVersion());
            return new AccountContext(attempt.getOwnerId(), "Tên cũ", AccountRoles.STAFF,
                    attempt.getAcceptedSecurityVersion(), false);
        });
    }

    // Fixture T1 tại boundary đã giữ giá: sử dụng ACC và DB thật, không phải
    // implementation confirm() hoàn chỉnh; chưa tạo Order hoặc thay đổi tồn.
    @TestConfiguration(proxyBeanMethods = false)
    static class T1Probe {

        @Bean
        WebMvcConfigurer t1Probe(AccountAccessService access, StaffCartRepository carts,
                CheckoutAttemptRepository attempts, TransactionTemplate transactions) {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                        @Override
                        public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                                Object handler) throws Exception {
                            String id = request.getHeader(ACCEPT_REQUEST);
                            if (id == null) return true;
                            var current = access.requireRole(AccountRoles.STAFF);
                            transactions.executeWithoutResult(status -> {
                                access.recheckForWrite(current);
                                var cart = carts.lockByOwner(current.id()).orElseThrow();
                                var attempt = attempts.lockById(UUID.fromString(id));
                                assertEquals(cart.getCartId(), attempt.getCartId());
                                assertEquals(current.id(), attempt.getOwnerId());
                                assertEquals(request.getSession(false).getId(), attempt.getSessionId());
                                assertEquals(cart.getVersion(), attempt.getConfirmedCartVersion());
                                attempt.accept(current.securityVersion());
                                attempts.save(attempt);
                            });
                            return true;
                        }
                    }).addPathPatterns("/account/password");
                }
            };
        }
    }
}
