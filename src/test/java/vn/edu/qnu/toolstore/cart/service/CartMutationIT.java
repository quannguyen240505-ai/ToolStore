package vn.edu.qnu.toolstore.cart.service;

import jakarta.persistence.EntityManager;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.javamoney.moneta.Money;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;
import static org.junit.jupiter.api.Assertions.*;
import static vn.edu.qnu.toolstore.cart.service.CartCommand.Action.ADD;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class CartMutationIT {

    @Autowired StaffCartRepository carts;
    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private final UserAccountIdentifier owner = UserAccountIdentifier.of(UUID.randomUUID().toString());
    private final Product product = new Product("Búa fixture", Money.of(70000, "VND"));
    private TransactionTemplate tx;
    private CartMutation mutations;
    private UUID cartId;

    @BeforeEach
    void createFixture() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        tx = new TransactionTemplate(transactionManager);
        tx.setTimeout(20);
        mutations = new CartMutation(carts, new CartProjection());
        cartId = tx.execute(status -> carts.save(new StaffCart(owner)).getCartId());
    }

    @AfterEach
    void cleanFixture() {
        if (cartId == null) {
            return;
        }
        tx.executeWithoutResult(status -> {
            entityManager.createQuery("delete from CartMutationReceipt r where r.cartId = :id")
                    .setParameter("id", cartId).executeUpdate();
            var cart = entityManager.find(StaffCart.class, cartId);
            if (cart != null) {
                entityManager.remove(cart);
            }
        });
    }

    @Test
    void duplicateConcurrentRequestIsAppliedOnlyOnce() throws Exception {
        var original = command();
        assertEquals("REPLAY", race(original, original));
        assertCommittedOnce(original);
    }

    @Test
    void concurrentDifferentRequestWithSameVersionIsRejected() throws Exception {
        var original = command();
        var competing = command();
        assertEquals("STALE_VERSION", race(original, competing));
        assertCommittedOnce(original);
        tx.executeWithoutResult(status -> assertTrue(carts.findReceipt(cartId, competing.requestId()).isEmpty()));
    }

    @Test
    void rollbackAfterActualMutationAndReceiptAllowsSafeRetry() {
        var request = command();
        assertThrows(IllegalStateException.class, () -> tx.executeWithoutResult(status -> {
            var cart = carts.lockByOwner(owner).orElseThrow();
            assertFalse(mutations.replayOrValidateVersion(cart, request));
            mutations.applyQuantity(cart, request, product, "SKU-IT", 85000, true, 10);
            entityManager.flush();
            throw new IllegalStateException("Fixture: lỗi trước commit");
        }));
        tx.executeWithoutResult(status -> {
            var cart = carts.findById(cartId).orElseThrow();
            assertEquals(0, cart.getVersion());
            assertTrue(cart.lines().isEmpty());
            assertTrue(carts.findReceipt(cartId, request.requestId()).isEmpty());
        });

        tx.executeWithoutResult(status -> {
            var cart = carts.lockByOwner(owner).orElseThrow();
            assertFalse(mutations.replayOrValidateVersion(cart, request));
            mutations.applyQuantity(cart, request, product, "SKU-IT", 85000, true, 10);
        });
        assertCommittedOnce(request);
    }

    @Test
    void overflowOfCurrentCartTotalRollsBackLineVersionAndReceipt() {
        var projection = new CartProjection();
        var earlier = new CartCommand(UUID.randomUUID(), 0, ADD, product.getId(), 1);
        var nextProduct = new Product("Kìm fixture", Money.of(70000, "VND"));
        var next = new CartCommand(UUID.randomUUID(), 1, ADD, nextProduct.getId(), 1);

        tx.executeWithoutResult(status -> {
            var cart = carts.lockByOwner(owner).orElseThrow();
            assertFalse(mutations.replayOrValidateVersion(cart, earlier));
            mutations.applyQuantity(cart, earlier, product, "SKU-IT", Long.MAX_VALUE, true, 10);
        });

        // Mô phỏng boundary MC-CART-02/03: từng dòng hợp lệ nhưng tổng mới bị tràn.
        // Inspect phải nằm trong transaction ghi, kể cả khi INSERT/UPDATE đã flush.
        assertThrows(ArithmeticException.class, () -> tx.executeWithoutResult(status -> {
            var cart = carts.lockByOwner(owner).orElseThrow();
            assertFalse(mutations.replayOrValidateVersion(cart, next));
            mutations.applyQuantity(cart, next, nextProduct, "SKU-IT-2", 1, true, 10);
            entityManager.flush();
            var current = cart.lines().stream()
                    .map(line -> projection.inspectLine(line, line.getSku(), "Sản phẩm fixture",
                            line.getLastSeenUnitPriceVnd(), true, 10))
                    .toList();
            projection.totalVnd(current);
        }));

        tx.executeWithoutResult(status -> {
            var cart = carts.findById(cartId).orElseThrow();
            assertEquals(1, cart.getVersion());
            assertEquals(1, cart.lines().size());
            assertEquals(product.getId(), cart.lines().getFirst().getProductId());
            assertEquals(Long.MAX_VALUE, cart.lines().getFirst().getLastSeenUnitPriceVnd());
            assertTrue(carts.findReceipt(cartId, earlier.requestId()).isPresent());
            assertTrue(carts.findReceipt(cartId, next.requestId()).isEmpty());
        });
    }

    private String race(CartCommand first, CartCommand second) throws Exception {
        // Hai transaction độc lập trên cùng giỏ đã được provisioning.
        // Chỉ kiểm khóa CART, chưa kiểm phối hợp khóa ACC/PRD/SALE/INV.
        var firstLocked = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(() -> tx.executeWithoutResult(status -> {
                var cart = carts.lockByOwner(owner).orElseThrow();
                firstLocked.countDown();
                await(secondStarted);
                assertFalse(mutations.replayOrValidateVersion(cart, first));
                mutations.applyQuantity(cart, first, product, "SKU-IT", 85000, true, 10);
            }));
            var two = executor.submit(() -> {
                await(firstLocked);
                try {
                    return tx.execute(status -> {
                        secondStarted.countDown();
                        var cart = carts.lockByOwner(owner).orElseThrow();
                        if (mutations.replayOrValidateVersion(cart, second)) {
                            return "REPLAY";
                        }
                        mutations.applyQuantity(cart, second, product, "SKU-IT", 85000, true, 10);
                        return "APPLIED";
                    });
                } catch (CartMutation.Rejected rejection) {
                    return rejection.reason().name();
                }
            });
            one.get(15, TimeUnit.SECONDS);
            return two.get(15, TimeUnit.SECONDS);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(8, TimeUnit.SECONDS), "Không đồng bộ được hai transaction");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private void assertCommittedOnce(CartCommand request) {
        tx.executeWithoutResult(status -> {
            var cart = carts.findById(cartId).orElseThrow();
            assertEquals(1, cart.getVersion());
            assertEquals(1, cart.lines().size());
            assertEquals(2, cart.lines().getFirst().getQuantity());
            var receipt = carts.findReceipt(cartId, request.requestId()).orElseThrow();
            assertEquals(request.commandHash(), receipt.getCommandHash());
            assertEquals(1, receipt.getCommittedVersion());
            var count = entityManager.createQuery(
                            "select count(r) from CartMutationReceipt r where r.cartId = :id", Long.class)
                    .setParameter("id", cartId).getSingleResult();
            assertEquals(1L, count);
        });
    }

    private CartCommand command() {
        return new CartCommand(UUID.randomUUID(), 0, ADD, product.getId(), 2);
    }
}
