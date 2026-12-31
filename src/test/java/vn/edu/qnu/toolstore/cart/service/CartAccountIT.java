package vn.edu.qnu.toolstore.cart.service;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.cart.support.CartSaleBrowser;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import({TestDatabaseGuard.class, CartAccountIT.Probe.class})
class CartAccountIT {

    private static final String PASSWORD = "local-cart-fixture";
    private static final String OPERATION = "X-Test-Cart-Operation";
    private static final String CART_ID = "X-Test-Cart-Id";
    private final List<UserAccountIdentifier> fixtures = new ArrayList<>();

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManager entityManager;
    @Autowired StaffCartRepository carts;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void requireDedicatedSchema() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
    }

    @AfterEach
    void dropFixtures() {
        for (var id : fixtures) {
            transactions.executeWithoutResult(status -> {
                carts.findByOwnerId(id).ifPresent(entityManager::remove);
                entityManager.flush();
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", id.toString());
                users.get(id).ifPresent(users::delete);
            });
        }
    }

    @Test
    void usesAuthenticatedStaffIdentityAndReopensOnlyThatAccountsCart() throws Exception {
        var first = register(AccountRoles.STAFF, false);
        var second = register(AccountRoles.STAFF, false);
        try (var a = new CartSaleBrowser(port); var b = new CartSaleBrowser(port);
                var another = new CartSaleBrowser(port)) {
            a.login(first.getUsername(), PASSWORD);
            b.login(second.getUsername(), PASSWORD);
            assertEquals("NONE", cartId(a, "existing"));
            UUID aId = UUID.fromString(cartId(a, "create"));
            UUID bId = UUID.fromString(cartId(b, "create"));
            assertNotEquals(aId, bId);
            another.login(first.getUsername(), PASSWORD);
            assertEquals(aId.toString(), cartId(another, "create"));
            assertEquals(aId.toString(), cartId(a, "existing"));
            transactions.executeWithoutResult(status -> {
                assertEquals(first.getId(), carts.findById(aId).orElseThrow().getOwnerId());
                assertEquals(second.getId(), carts.findById(bId).orElseThrow().getOwnerId());
                assertTrue(carts.findById(aId).orElseThrow().lines().isEmpty());
            });
        }
    }

    @Test
    void rejectsOwnerManagerTemporaryPasswordAndUnauthenticatedSession() throws Exception {
        for (var role : List.of(AccountRoles.OWNER, AccountRoles.MANAGER, AccountRoles.STAFF)) {
            var account = register(role, role.equals(AccountRoles.STAFF));
            try (var browser = new CartSaleBrowser(port)) {
                browser.login(account.getUsername(), PASSWORD);
                assertEquals(403, browser.probe(OPERATION, "create").statusCode());
            }
            transactions.executeWithoutResult(status ->
                    assertTrue(carts.findByOwnerId(account.getId()).isEmpty()));
        }
        try (var anonymous = new CartSaleBrowser(port)) {
            var denied = anonymous.probe(OPERATION, "create");
            assertEquals(302, denied.statusCode());
            assertTrue(denied.headers().firstValue(CART_ID).isEmpty());
        }
    }

    @Test
    void twoAuthenticatedSessionsCreateExactlyOneCartUnderAccountLock() throws Exception {
        var staff = register(AccountRoles.STAFF, false);
        try (var a = new CartSaleBrowser(port); var b = new CartSaleBrowser(port);
                var pool = Executors.newFixedThreadPool(2)) {
            a.login(staff.getUsername(), PASSWORD);
            b.login(staff.getUsername(), PASSWORD);
            var ready = new CountDownLatch(2);
            var go = new CountDownLatch(1);
            var first = pool.submit(() -> {
                ready.countDown();
                assertTrue(go.await(10, TimeUnit.SECONDS));
                return cartId(a, "create");
            });
            var second = pool.submit(() -> {
                ready.countDown();
                assertTrue(go.await(10, TimeUnit.SECONDS));
                return cartId(b, "create");
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            String id = first.get(35, TimeUnit.SECONDS);
            assertEquals(id, second.get(35, TimeUnit.SECONDS));
            transactions.executeWithoutResult(status -> {
                var saved = carts.findByOwnerId(staff.getId()).orElseThrow();
                assertEquals(id, saved.getCartId().toString());
                assertEquals(0, saved.getVersion());
                assertEquals(1L, entityManager.createQuery(
                                "select count(c) from StaffCart c where c.ownerId = :id", Long.class)
                        .setParameter("id", staff.getId()).getSingleResult());
            });
        }
    }

    private String cartId(CartSaleBrowser browser, String operation) throws Exception {
        var response = browser.probe(OPERATION, operation);
        assertEquals(200, response.statusCode());
        return response.headers().firstValue(CART_ID).orElseThrow();
    }

    private UserAccount register(Role role, boolean temporary) {
        String unique = UUID.randomUUID().toString();
        return transactions.execute(status -> {
            var account = users.create("cart-" + unique, UnencryptedPassword.of(PASSWORD),
                    unique + "@fixture.test", role);
            fixtures.add(account.getId());
            profiles.save(AccountProfileFixtures.profile(account, unique, temporary));
            return account;
        });
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Probe {

        @Bean
        WebMvcConfigurer cartProbe(CartService service, TransactionTemplate transactions) {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                        @Override
                        public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                                Object handler) throws Exception {
                            String operation = request.getHeader(OPERATION);
                            if (operation == null) {
                                return true;
                            }
                            try {
                                String id = transactions.execute(status -> switch (operation) {
                                    case "create" -> service.lockOrCreateOwnCart().getCartId().toString();
                                    case "existing" -> service.lockOwnCart()
                                            .map(cart -> cart.getCartId().toString()).orElse("NONE");
                                    default -> throw new IllegalArgumentException("Unknown fixture request");
                                });
                                response.setHeader(CART_ID, id);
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
