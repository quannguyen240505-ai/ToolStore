package vn.edu.qnu.toolstore.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.javamoney.moneta.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.accountancy.Accountancy;
import org.salespointframework.accountancy.OrderPaymentEntry;
import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.salespointframework.order.Order;
import org.salespointframework.order.Order.OrderIdentifier;
import org.salespointframework.order.OrderCompletionFailure;
import org.salespointframework.order.OrderManagement;
import org.salespointframework.quantity.Quantity;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.ToolStoreApplication;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;
import vn.edu.qnu.toolstore.inventory.domain.ReceiptState;
import vn.edu.qnu.toolstore.inventory.domain.StockChange;
import vn.edu.qnu.toolstore.inventory.domain.StockReceipt;
import vn.edu.qnu.toolstore.inventory.repository.InventoryLockRepository;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.inventory.repository.StockReceiptRepository;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.sale.domain.SaleResult;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.product.domain.PriceChange;
import vn.edu.qnu.toolstore.product.repository.PriceChangeRepository;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.sale.domain.SimulatedTransferMethod;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = ToolStoreApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class SalespointDomainMappingIT {

    private static final Instant NOW = Instant.parse("2026-12-29T03:00:00Z");
    private static final ZoneId STORE_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDateTime LOCAL_NOW = LocalDateTime.ofInstant(NOW, STORE_ZONE);

    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountManagement users;
    @Autowired ToolProductCatalog products;
    @Autowired PriceChangeRepository prices;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired OrderManagement<Order> orders;
    @Autowired Accountancy accountancy;
    @Autowired InventoryMetadataRepository metadata;
    @Autowired StockReceiptRepository receipts;
    @Autowired InventoryLockRepository inventoryLocks;

    private TransactionTemplate transactions;

    @BeforeEach
    void requireDedicatedSchema() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        transactions = new TransactionTemplate(transactionManager);
        transactions.setTimeout(20);
    }

    @Test
    void nativeAccountProfileAndProductSubclassRoundTrip() {
        rollbackFixture(fixture -> {
            entityManager.flush();
            entityManager.clear();

            var user = users.get(fixture.userId()).orElseThrow();
            var profile = entityManager.find(AccountProfile.class, fixture.userId());
            // Kiểm tra quan hệ @MapsId/@OneToOne bằng mapping thật, không mở thêm getter production.
            var linkedAccount = entityManager.createQuery(
                    "select p.account from AccountProfile p where p.accountId = :id", UserAccount.class)
                    .setParameter("id", fixture.userId()).getSingleResult();
            assertEquals(user.getId(), linkedAccount.getId());
            assertTrue(user.hasRole(Role.of("STAFF")));
            assertTrue(user.isEnabled());
            assertTrue(profile.mustChangePassword());
            assertEquals("Mapping fixture", profile.fullName());
            profile.revokeSessions();
            var product = products.findById(fixture.productId()).orElseThrow();
            assertInstanceOf(ToolProduct.class, entityManager.find(Product.class, fixture.productId()));
            assertEquals(fixture.sku(), product.getSku());
            assertEquals("8 inch", product.getSpecifications().get("size"));
            assertEquals(Money.of(150_000, "VND"), product.getPrice());
            assertEquals(5, metadata.findById(fixture.productId()).orElseThrow().getThreshold());
            assertEquals(10, stock(fixture.productId()));
            entityManager.flush();
            entityManager.clear();
            assertEquals(1, entityManager.find(AccountProfile.class, fixture.userId()).securityVersion());
        });
    }

    @Test
    void effectivePriceQueryUsesVietnamMidnightAndLatestRevision() {
        rollbackFixture(fixture -> {
            Instant midnight = NOW.atZone(STORE_ZONE).toLocalDate().plusDays(1)
                    .atStartOfDay(STORE_ZONE).toInstant();
            assertEquals(Instant.parse("2026-12-29T17:00:00Z"), midnight);
            entityManager.persist(new PriceChange(fixture.productId(), 1, 120_000,
                    fixture.userId(), "Mapping fixture", NOW, midnight));
            entityManager.persist(new PriceChange(fixture.productId(), 2, 125_000,
                    fixture.userId(), "Mapping fixture", NOW.plusSeconds(60), midnight));
            entityManager.flush();
            entityManager.clear();
            assertTrue(prices.latestEffective(fixture.productId(), midnight.minusSeconds(1)).isEmpty());
            assertEquals(125_000, prices.latestEffective(fixture.productId(), midnight).orElseThrow().getPriceVnd());
            assertEquals(Money.of(150_000, "VND"), products.findById(fixture.productId()).orElseThrow().getPrice());
        });
    }

    @Test
    void receiptLinesAndCompletedSnapshotsRoundTripWithTheNativeStock() {
        rollbackFixture(fixture -> {
            // Production INV aggregate/repositories; caller performs the already-defined service sequence.
            var receipt = receipts.save(new StockReceipt(fixture.userId()));
            receipt.addLine(fixture.productId(), 3);
            receipt.addLine(fixture.productId(), 2);
            receipt.changeNote("Nhập hàng fixture");
            entityManager.flush();
            entityManager.clear();

            receipt = receipts.lockById(receipt.getId()).orElseThrow();
            var item = inventoryLocks.lockByProductIds(List.of(fixture.productId())).getFirst();
            int before = item.getQuantity().getAmount().intValueExact();
            item.increaseQuantity(Quantity.of(5));
            receipt.recordStock(fixture.productId(), new StockChange(before, before + 5));
            metadata.lockById(fixture.productId()).orElseThrow().markUpdated(LOCAL_NOW.plusHours(1));
            receipt.complete("PN-" + fixture.sku(), LOCAL_NOW.plusHours(1));
            entityManager.flush();
            entityManager.clear();

            var reloaded = receipts.findById(receipt.getId()).orElseThrow();
            assertEquals(ReceiptState.COMPLETED, reloaded.getState());
            assertEquals(1, reloaded.getLines().size());
            assertEquals(5, reloaded.getLines().getFirst().getQuantity());
            assertEquals(10, reloaded.getLines().getFirst().getQuantityBefore());
            assertEquals(15, reloaded.getLines().getFirst().getQuantityAfter());
            assertEquals(15, stock(fixture.productId()));
            assertEquals(LOCAL_NOW.plusHours(1), metadata.findById(fixture.productId()).orElseThrow().getUpdatedAt());
        });
    }

    @Test
    void nativeOrderPersistsLockedHistoryAndListenerDecreasesStockExactlyOnce() {
        rollbackFixture(fixture -> {
            var cart = entityManager.find(StaffCart.class, fixture.cartId());
            assertEquals(2, cart.lines().getFirst().getQuantity());
            assertEquals(fixture.productId(), cart.lines().getFirst().getProductId());

            // Confirmed snapshot is intentionally different from the current catalog price.
            var order = createOrder(fixture, 2);
            var managed = (ToolStoreOrder) orders.save(order);
            assertTrue(orders.payOrder(managed));
            assertEquals(10, stock(fixture.productId()), "Payment alone must not decrement stock");
            orders.completeOrder(managed);
            assertEquals(8, stock(fixture.productId()), "Listener must run in the same transaction");
            metadata.lockById(fixture.productId()).orElseThrow().markUpdated(LOCAL_NOW.plusHours(1));
            assertEquals(8, stock(fixture.productId()), "Metadata update must not decrement stock again");
            cart.clear();
            var attempt = entityManager.find(CheckoutAttempt.class, fixture.attemptId());
            attempt.accept(0);
            attempt.complete(SaleResult.completed(attempt.getAttemptId(), managed.getId(), managed.getOrderCode()));
            entityManager.flush();
            entityManager.clear();

            var stored = assertInstanceOf(ToolStoreOrder.class, orders.get(managed.getId()).orElseThrow());
            assertTrue(stored.isCompleted());
            assertEquals("M03_TOOL_STORE_ORDER", jdbc.queryForObject(
                    "SELECT dtype FROM orders WHERE sale_order_code = ?", String.class, stored.getOrderCode()));
            assertEquals("Mapping fixture", stored.getSellerNameSnapshot());
            assertEquals(NOW, stored.getSoldAt());
            assertEquals(fixture.attemptId(), stored.getAttemptId());
            assertEquals(order.getOrderCode(), stored.getOrderCode());
            assertEquals(Money.of(240_000, "VND"), stored.getTotal());
            assertEquals(fixture.productId(), stored.getOrderLines().stream().findFirst().orElseThrow()
                    .getProductIdentifier());
            assertEquals("Locked tool name", stored.getOrderLines().stream().findFirst().orElseThrow()
                    .getProductName());
            assertEquals(fixture.sku(), stored.getLineDetails().getFirst().getSku());
            assertEquals(120_000, stored.getLineDetails().getFirst().getUnitPriceVnd());
            assertEquals(250_000L, stored.getPaymentInfo().getCashGivenVnd());
            assertEquals(10_000L, stored.getPaymentInfo().getChangeVnd());
            assertEquals(1, accountancy.findAll(OrderPaymentEntry.class).stream().filter(e -> e.belongsTo(stored)).count());
            assertEquals(Money.of(150_000, "VND"), products.findById(fixture.productId()).orElseThrow().getPrice());
            assertTrue(entityManager.find(StaffCart.class, fixture.cartId()).lines().isEmpty());
            assertEquals(CheckoutState.COMPLETED,
                    entityManager.find(CheckoutAttempt.class, fixture.attemptId()).getState());
            assertEquals(8, stock(fixture.productId()));
        });
    }

    @Test
    void existingOrderDiscriminatorCheckAcceptsProductionOrderAndRejectsUnknownType() {
        rollbackFixture(fixture -> {
            var order = orders.save(createOrder(fixture, 2));
            entityManager.flush();
            var code = ((ToolStoreOrder) order).getOrderCode();
            // Kiểm CHECK thật của MySQL, không sửa DDL. Mã discriminator ngoài hierarchy phải bị từ chối.
            assertEquals("M03_TOOL_STORE_ORDER", jdbc.queryForObject(
                    "SELECT dtype FROM orders WHERE sale_order_code = ?", String.class, code));
            var failure = assertThrows(org.springframework.dao.DataAccessException.class, () ->
                    jdbc.update("UPDATE orders SET dtype = ? WHERE sale_order_code = ?", "INVALID_ORDER", code));
            boolean checkViolation = false;
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.sql.SQLException sql && sql.getErrorCode() == 3819) {
                    checkViolation = true;
                    break;
                }
            }
            assertTrue(checkViolation, "MySQL phải từ chối bằng CHECK constraint (3819)");
        });
    }

    @Test
    void simulatedTransferMarkerAndPaymentInfoRoundTripWithoutCashFields() {
        rollbackFixture(fixture -> {
            var code = "DH-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                    .toUpperCase(java.util.Locale.ROOT);
            var draft = new ToolStoreOrder(fixture.attemptId(), code, fixture.userId(),
                    "Mapping fixture", NOW, PaymentInfo.transfer("TRANSFER-FIXTURE"));
            draft.addLockedLine(new CheckoutLine(fixture.productId(), fixture.sku(), 2, 120_000), "Locked tool name");
            var order = (ToolStoreOrder) orders.save(draft);
            assertTrue(orders.payOrder(order));
            orders.completeOrder(order);
            entityManager.flush();
            entityManager.clear();

            var saved = assertInstanceOf(ToolStoreOrder.class, orders.get(order.getId()).orElseThrow());
            assertInstanceOf(SimulatedTransferMethod.class, saved.getPaymentMethod());
            assertEquals(PaymentKind.BANK_TRANSFER, saved.getPaymentInfo().getMethod());
            assertEquals("TRANSFER-FIXTURE", saved.getPaymentInfo().getTransferCode());
            assertNull(saved.getPaymentInfo().getCashGivenVnd());
            assertNull(saved.getPaymentInfo().getChangeVnd());
            assertEquals(Money.of(240_000, "VND"), saved.getTotal());
            assertEquals(8, stock(fixture.productId()));
        });
    }

    @Test
    void acceptedAttemptSurvivesFailedT2WhileOrderStockCartAndMetadataRollback() {
        var fixture = transactions.execute(status -> seed());
        assertNotNull(fixture);
        try {
            transactions.executeWithoutResult(status -> {
                var attempt = entityManager.find(CheckoutAttempt.class, fixture.attemptId());
                attempt.accept(0);
            });
            // T1 committed; start a new transaction to simulate T2.
            var orderId = new OrderIdentifier[1];
            assertThrows(InjectedFailure.class, () -> transactions.executeWithoutResult(status -> {
                var attempt = entityManager.find(CheckoutAttempt.class, fixture.attemptId(),
                        LockModeType.PESSIMISTIC_WRITE);
                assertEquals(CheckoutState.PROCESSING, attempt.getState());
                inventoryLocks.lockByProductIds(List.of(fixture.productId()));
                var order = (ToolStoreOrder) orders.save(createOrder(fixture, 2));
                orderId[0] = order.getId();
                assertTrue(orders.payOrder(order));
                orders.completeOrder(order);
                assertEquals(8, stock(fixture.productId()));
                metadata.lockById(fixture.productId()).orElseThrow().markUpdated(LOCAL_NOW.plusHours(1));
                entityManager.find(StaffCart.class, fixture.cartId()).clear();
                attempt.complete(SaleResult.completed(attempt.getAttemptId(), order.getId(), order.getOrderCode()));
                entityManager.flush();
                throw new InjectedFailure();
            }));

            transactions.executeWithoutResult(status -> {
                assertEquals(CheckoutState.PROCESSING,
                        entityManager.find(CheckoutAttempt.class, fixture.attemptId()).getState());
                assertFalse(orders.contains(orderId[0]));
                assertEquals(0L, entityManager.createQuery("""
                        select count(e) from OrderPaymentEntry e where e.orderIdentifier = :orderId
                        """, Long.class).setParameter("orderId", orderId[0]).getSingleResult());
                assertEquals(10, stock(fixture.productId()));
                assertEquals(LOCAL_NOW, metadata.findById(fixture.productId()).orElseThrow().getUpdatedAt());
                assertEquals(2, entityManager.find(StaffCart.class, fixture.cartId())
                        .lines().getFirst().getQuantity());
            });
        } finally {
            cleanup(fixture);
        }
    }

    @Test
    void nativeListenerRejectsInsufficientStockWithoutCommittingOrderOrPayment() {
        var fixture = transactions.execute(status -> seed());
        assertNotNull(fixture);
        try {
            var orderId = new OrderIdentifier[1];
            assertThrows(OrderCompletionFailure.class, () -> transactions.executeWithoutResult(status -> {
                var order = (ToolStoreOrder) orders.save(createOrder(fixture, 11));
                orderId[0] = order.getId();
                assertTrue(orders.payOrder(order));
                orders.completeOrder(order);
            }));
            transactions.executeWithoutResult(status -> {
                assertEquals(10, stock(fixture.productId()));
                assertNotNull(orderId[0]);
                assertFalse(orders.contains(orderId[0]));
            });
        } finally {
            cleanup(fixture);
        }
    }

    @Test
    void nativeStockLockBlocksConcurrentWriterAndReadsCommittedQuantity() throws Exception {
        var fixture = transactions.execute(status -> seed());
        assertNotNull(fixture);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var firstLocked = new CountDownLatch(1);
            var releaseFirst = new CountDownLatch(1);
            var secondStarted = new CountDownLatch(1);
            var first = pool.submit(() -> transactions.executeWithoutResult(status -> {
                var item = inventoryLocks.lockByProductIds(List.of(fixture.productId())).getFirst();
                item.increaseQuantity(Quantity.of(2));
                firstLocked.countDown();
                await(releaseFirst);
            }));
            try {
                assertTrue(firstLocked.await(8, TimeUnit.SECONDS));
                var second = pool.submit(() -> transactions.execute(status -> {
                    secondStarted.countDown();
                    return inventoryLocks.lockByProductIds(List.of(fixture.productId())).getFirst()
                            .getQuantity().getAmount().intValueExact();
                }));
                assertTrue(secondStarted.await(8, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> second.get(300, TimeUnit.MILLISECONDS));
                releaseFirst.countDown();
                first.get(10, TimeUnit.SECONDS);
                assertEquals(12, second.get(10, TimeUnit.SECONDS));
            } finally {
                releaseFirst.countDown();
            }
        } finally {
            cleanup(fixture);
        }
    }

    @Test
    void receiptAndMetadataLocksRefreshEarlierReads() {
        var fixture = transactions.execute(status -> seed());
        assertNotNull(fixture);
        var receiptId = transactions.execute(status -> {
            var receipt = new StockReceipt(fixture.userId());
            receipt.addLine(fixture.productId(), 2);
            receipts.save(receipt);
            return receipt.getId();
        });
        assertNotNull(receiptId);

        try {
            transactions.executeWithoutResult(status -> {
                // Read both entities before a different transaction commits changes.
                var staleReceipt = receipts.findById(receiptId).orElseThrow();
                var staleMetadata = metadata.findById(fixture.productId()).orElseThrow();
                assertEquals(ReceiptState.DRAFT, staleReceipt.getState());
                assertEquals(2, staleReceipt.getLines().getFirst().getQuantity());
                assertEquals(5, staleMetadata.getThreshold());

                var writer = new TransactionTemplate(transactionManager);
                writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                writer.setTimeout(20);
                writer.executeWithoutResult(writeStatus -> {
                    var receipt = receipts.lockById(receiptId).orElseThrow();
                    var item = inventoryLocks.lockByProductIds(List.of(fixture.productId())).getFirst();
                    var info = metadata.lockById(fixture.productId()).orElseThrow();
                    receipt.updateLine(fixture.productId(), 3);
                    item.increaseQuantity(Quantity.of(3));
                    receipt.recordStock(fixture.productId(), new StockChange(10, 13));
                    info.changeThreshold(9);
                    info.markUpdated(LOCAL_NOW.plusHours(1));
                    receipt.complete("PN-" + fixture.sku(), LOCAL_NOW.plusHours(1));
                });

                // The persistence context already contains old versions of these objects.
                var receipt = receipts.lockById(receiptId).orElseThrow();
                var info = metadata.lockById(fixture.productId()).orElseThrow();
                assertEquals(ReceiptState.COMPLETED, receipt.getState());
                assertEquals(3, receipt.getLines().getFirst().getQuantity());
                assertEquals(13, receipt.getLines().getFirst().getQuantityAfter());
                assertEquals(9, info.getThreshold());
                assertEquals(LOCAL_NOW.plusHours(1), info.getUpdatedAt());
            });
        } finally {
            transactions.executeWithoutResult(status -> receipts.deleteById(receiptId));
            cleanup(fixture);
        }
    }

    @Test
    void receiptAndMetadataLocksRequireExistingTransaction() {
        assertThrows(IllegalTransactionStateException.class,
                () -> receipts.lockById(UUID.randomUUID()));
        assertThrows(IllegalTransactionStateException.class,
                () -> metadata.lockById(ProductIdentifier.of("not-persisted")));
    }

    @Test
    void databaseRejectsTwoOrdersForTheSameAttempt() {
        var fixture = transactions.execute(status -> seed());
        assertNotNull(fixture);
        try {
            var failure = assertThrows(RuntimeException.class, () -> transactions.executeWithoutResult(status -> {
                orders.save(createOrder(fixture, 2));
                entityManager.flush();
                // Different order code, same attemptId. The database must enforce uniqueness.
                orders.save(createOrder(fixture, 2));
                entityManager.flush();
            }));
            assertTrue(hasConstraintViolation(failure), "Expected a database uniqueness constraint failure");
            transactions.executeWithoutResult(status -> {
                assertEquals(0L, entityManager.createQuery("""
                        select count(o) from ToolStoreOrder o where o.attemptId = :attemptId
                        """, Long.class).setParameter("attemptId", fixture.attemptId()).getSingleResult());
                assertEquals(10, stock(fixture.productId()));
            });
        } finally {
            cleanup(fixture);
        }
    }

    @Test
    void inventoryLockRequiresExistingTransaction() {
        assertThrows(IllegalTransactionStateException.class,
                () -> inventoryLocks.lockByProductIds(List.of(ProductIdentifier.of("not-persisted"))));
    }

    private void rollbackFixture(Consumer<Fixture> check) {
        transactions.executeWithoutResult(status -> {
            try {
                check.accept(seed());
            } finally {
                status.setRollbackOnly();
            }
        });
    }

    private Fixture seed() {
        String key = UUID.randomUUID().toString();
        var user = users.create("m03-" + key, UnencryptedPassword.of("fixture-only-" + key),
                key + "@example.invalid", Role.of("STAFF"));
        entityManager.persist(AccountProfile.forNewAccount(user, "Mapping fixture", key, NOW));
        var product = products.save(new ToolProduct("M03-" + key, "Current tool name", 150_000,
                "Kìm", "Cái", "Fixture", "fixture.png", null, null, "8 inch",
                Map.of("size", "8 inch"), ProductStatus.ACTIVE));
        inventory.save(new UniqueInventoryItem(product, Quantity.of(10)));
        metadata.save(new InventoryMetadata(product.getId(), LOCAL_NOW));
        var cart = new StaffCart(user.getId());
        cart.put(new CartLine(product.getId(), product.getSku(), 2, 120_000));
        entityManager.persist(cart);
        var attempt = new CheckoutAttempt(cart.getCartId(), user.getId(), "m03-session-" + key,
                UUID.randomUUID(), NOW, cart.getVersion(),
                List.of(new CheckoutLine(product.getId(), product.getSku(), 2, 120_000)));
        attempt.selectMethod(PaymentKind.CASH);
        attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(250_000, 10_000)));
        entityManager.persist(attempt);
        entityManager.flush();
        return new Fixture(user.getId(), product.getId(), product.getSku(), cart.getCartId(), attempt.getAttemptId());
    }

    private ToolStoreOrder createOrder(Fixture fixture, int quantity) {
        var code = "DH-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(java.util.Locale.ROOT);
        long total = Math.multiplyExact(120_000L, quantity);
        var order = new ToolStoreOrder(fixture.attemptId(), code, fixture.userId(),
                "Mapping fixture", NOW, PaymentInfo.cash(total + 10_000, 10_000));
        order.addLockedLine(new CheckoutLine(fixture.productId(), fixture.sku(), quantity, 120_000),
                "Locked tool name");
        return order;
    }

    private int stock(ProductIdentifier productId) {
        return inventory.findByProductIdentifier(productId).orElseThrow().getQuantity().getAmount().intValueExact();
    }

    private void cleanup(Fixture fixture) {
        transactions.executeWithoutResult(status -> {
            // Delete only rows created by this committed fixture, never reset the schema.
            entityManager.remove(entityManager.find(CheckoutAttempt.class, fixture.attemptId()));
            entityManager.remove(entityManager.find(StaffCart.class, fixture.cartId()));
            entityManager.remove(entityManager.find(AccountProfile.class, fixture.userId()));
            metadata.deleteById(fixture.productId());
            inventory.delete(inventory.findByProductIdentifier(fixture.productId()).orElseThrow());
            entityManager.flush();
            products.deleteById(fixture.productId());
            users.delete(users.get(fixture.userId()).orElseThrow());
        });
    }

    private static boolean hasConstraintViolation(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException) {
                return true;
            }
        }
        return false;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for concurrent transaction");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    private record Fixture(UserAccountIdentifier userId, ProductIdentifier productId, String sku,
                           UUID cartId, UUID attemptId) {
    }

    private static class InjectedFailure extends RuntimeException {
    }
}

