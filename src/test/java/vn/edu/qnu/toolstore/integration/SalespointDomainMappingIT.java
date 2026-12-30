package vn.edu.qnu.toolstore.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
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
import org.salespointframework.payment.Cash;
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
import vn.edu.qnu.toolstoremapping.MappingAccountProfile;
import vn.edu.qnu.toolstoremapping.MappingCartLine;
import vn.edu.qnu.toolstoremapping.MappingCheckoutAttempt;
import vn.edu.qnu.toolstoremapping.MappingPaymentInfo;
import vn.edu.qnu.toolstoremapping.MappingPriceChange;
import vn.edu.qnu.toolstoremapping.MappingStaffCart;
import vn.edu.qnu.toolstoremapping.MappingSimulatedTransferMethod;
import vn.edu.qnu.toolstoremapping.MappingToolProduct;
import vn.edu.qnu.toolstoremapping.MappingToolProductCatalog;
import vn.edu.qnu.toolstoremapping.MappingToolStoreOrder;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = ToolStoreApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import({DomainMappingConfiguration.class, TestDatabaseGuard.class})
class SalespointDomainMappingIT {

    private static final Instant NOW = Instant.parse("2026-12-29T03:00:00Z");
    private static final ZoneId STORE_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDateTime LOCAL_NOW = LocalDateTime.ofInstant(NOW, STORE_ZONE);

    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountManagement users;
    @Autowired MappingToolProductCatalog products;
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
            var profile = entityManager.find(MappingAccountProfile.class, fixture.userId());
            assertEquals(user.getId(), profile.getAccount().getId());
            assertTrue(user.hasRole(Role.of("STAFF")));
            assertTrue(user.isEnabled());
            assertTrue(profile.isMustChangePassword());
            assertEquals("Mapping fixture", profile.getFullName());
            profile.revokeSessions();
            var product = products.findById(fixture.productId()).orElseThrow();
            assertInstanceOf(MappingToolProduct.class, entityManager.find(Product.class, fixture.productId()));
            assertEquals(fixture.sku(), product.getSku());
            assertEquals("8 inch", product.getSpecifications().get("size"));
            assertEquals(Money.of(150_000, "VND"), product.getPrice());
            assertEquals(5, metadata.findById(fixture.productId()).orElseThrow().getThreshold());
            assertEquals(10, stock(fixture.productId()));
            entityManager.flush();
            entityManager.clear();
            assertEquals(1, entityManager.find(MappingAccountProfile.class, fixture.userId()).getSecurityVersion());
        });
    }

    @Test
    void effectivePriceQueryUsesVietnamMidnightAndLatestRevision() {
        rollbackFixture(fixture -> {
            Instant midnight = NOW.atZone(STORE_ZONE).toLocalDate().plusDays(1)
                    .atStartOfDay(STORE_ZONE).toInstant();
            assertEquals(Instant.parse("2026-12-29T17:00:00Z"), midnight);
            entityManager.persist(new MappingPriceChange(fixture.productId(), 1, 120_000,
                    fixture.userId(), NOW, midnight));
            entityManager.persist(new MappingPriceChange(fixture.productId(), 2, 125_000,
                    fixture.userId(), NOW.plusSeconds(60), midnight));
            entityManager.flush();
            entityManager.clear();
            assertTrue(effectivePrice(fixture.productId(), midnight.minusSeconds(1)).isEmpty());
            assertEquals(125_000, effectivePrice(fixture.productId(), midnight).getFirst().getPriceVnd());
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
            var cart = entityManager.find(MappingStaffCart.class, fixture.cartId());
            assertEquals(2, cart.getLines().getFirst().getQuantity());
            assertEquals(fixture.productId(), cart.getLines().getFirst().getProductId());

            // Confirmed snapshot is intentionally different from the current catalog price.
            var order = createOrder(fixture, 2);
            var managed = (MappingToolStoreOrder) orders.save(order);
            assertTrue(orders.payOrder(managed));
            assertEquals(10, stock(fixture.productId()), "Payment alone must not decrement stock");
            orders.completeOrder(managed);
            assertEquals(8, stock(fixture.productId()), "Listener must run in the same transaction");
            metadata.lockById(fixture.productId()).orElseThrow().markUpdated(LOCAL_NOW.plusHours(1));
            assertEquals(8, stock(fixture.productId()), "Metadata update must not decrement stock again");
            cart.clear();
            entityManager.find(MappingCheckoutAttempt.class, fixture.attemptId()).complete();
            entityManager.flush();
            entityManager.clear();

            var stored = assertInstanceOf(MappingToolStoreOrder.class, orders.get(managed.getId()).orElseThrow());
            assertTrue(stored.isCompleted());
            assertEquals(fixture.attemptId(), stored.getAttemptId());
            assertEquals(order.getOrderCode(), stored.getOrderCode());
            assertEquals(Money.of(240_000, "VND"), stored.getTotal());
            assertEquals(fixture.productId(), stored.getOrderLines().stream().findFirst().orElseThrow()
                    .getProductIdentifier());
            assertEquals("Locked tool name", stored.getOrderLines().stream().findFirst().orElseThrow()
                    .getProductName());
            assertEquals(fixture.sku(), stored.details().getFirst().getSkuSnapshot());
            assertEquals(120_000, stored.details().getFirst().getUnitPriceVnd());
            assertEquals(250_000L, stored.getPaymentInfo().getCashGivenVnd());
            assertEquals(10_000L, stored.getPaymentInfo().getChangeVnd());
            assertEquals(1, accountancy.findAll(OrderPaymentEntry.class).stream().filter(e -> e.belongsTo(stored)).count());
            assertEquals(Money.of(150_000, "VND"), products.findById(fixture.productId()).orElseThrow().getPrice());
            assertTrue(entityManager.find(MappingStaffCart.class, fixture.cartId()).getLines().isEmpty());
            assertEquals(MappingCheckoutAttempt.State.COMPLETED,
                    entityManager.find(MappingCheckoutAttempt.class, fixture.attemptId()).getState());
            assertEquals(8, stock(fixture.productId()));
        });
    }

    @Test
    void simulatedTransferMarkerAndPaymentInfoRoundTripWithoutCashFields() {
        rollbackFixture(fixture -> {
            var code = "DH-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                    .toUpperCase(java.util.Locale.ROOT);
            var draft = new MappingToolStoreOrder(fixture.userId(), code, fixture.attemptId(),
                    "Mapping fixture", NOW, MappingPaymentInfo.transfer("TRANSFER-FIXTURE"));
            draft.addLockedLine(fixture.productId(), fixture.sku(), "Locked tool name", 2, 120_000);
            draft.setPaymentMethod(new MappingSimulatedTransferMethod());
            var order = (MappingToolStoreOrder) orders.save(draft);
            assertTrue(orders.payOrder(order));
            orders.completeOrder(order);
            entityManager.flush();
            entityManager.clear();

            var saved = assertInstanceOf(MappingToolStoreOrder.class, orders.get(order.getId()).orElseThrow());
            assertInstanceOf(MappingSimulatedTransferMethod.class, saved.getPaymentMethod());
            assertEquals("BANK_TRANSFER", saved.getPaymentInfo().getMethod());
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
                var attempt = entityManager.find(MappingCheckoutAttempt.class, fixture.attemptId());
                attempt.accept();
            });
            // T1 committed; start a new transaction to simulate T2.
            var orderId = new OrderIdentifier[1];
            assertThrows(InjectedFailure.class, () -> transactions.executeWithoutResult(status -> {
                var attempt = entityManager.find(MappingCheckoutAttempt.class, fixture.attemptId(),
                        LockModeType.PESSIMISTIC_WRITE);
                assertEquals(MappingCheckoutAttempt.State.PROCESSING, attempt.getState());
                inventoryLocks.lockByProductIds(List.of(fixture.productId()));
                var order = (MappingToolStoreOrder) orders.save(createOrder(fixture, 2));
                orderId[0] = order.getId();
                assertTrue(orders.payOrder(order));
                orders.completeOrder(order);
                assertEquals(8, stock(fixture.productId()));
                metadata.lockById(fixture.productId()).orElseThrow().markUpdated(LOCAL_NOW.plusHours(1));
                entityManager.find(MappingStaffCart.class, fixture.cartId()).clear();
                attempt.complete();
                entityManager.flush();
                throw new InjectedFailure();
            }));

            transactions.executeWithoutResult(status -> {
                assertEquals(MappingCheckoutAttempt.State.PROCESSING,
                        entityManager.find(MappingCheckoutAttempt.class, fixture.attemptId()).getState());
                assertFalse(orders.contains(orderId[0]));
                assertEquals(0L, entityManager.createQuery("""
                        select count(e) from OrderPaymentEntry e where e.orderIdentifier = :orderId
                        """, Long.class).setParameter("orderId", orderId[0]).getSingleResult());
                assertEquals(10, stock(fixture.productId()));
                assertEquals(LOCAL_NOW, metadata.findById(fixture.productId()).orElseThrow().getUpdatedAt());
                assertEquals(2, entityManager.find(MappingStaffCart.class, fixture.cartId())
                        .getLines().getFirst().getQuantity());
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
                var order = (MappingToolStoreOrder) orders.save(createOrder(fixture, 11));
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
                        select count(o) from MappingToolStoreOrder o where o.attemptId = :attemptId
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

    private List<MappingPriceChange> effectivePrice(ProductIdentifier productId, Instant asOf) {
        return entityManager.createQuery("""
                select p from MappingPriceChange p where p.productId = :productId and p.effectiveAt <= :asOf
                order by p.effectiveAt desc, p.revision desc
                """, MappingPriceChange.class).setParameter("productId", productId)
                .setParameter("asOf", asOf).setMaxResults(1).getResultList();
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
        entityManager.persist(new MappingAccountProfile(user, "Mapping fixture", key, NOW));
        var product = products.save(new MappingToolProduct("M03-" + key, "Current tool name", 150_000));
        inventory.save(new UniqueInventoryItem(product, Quantity.of(10)));
        metadata.save(new InventoryMetadata(product.getId(), LOCAL_NOW));
        var cart = new MappingStaffCart(user.getId(),
                new MappingCartLine(product.getId(), product.getSku(), 2, 120_000));
        entityManager.persist(cart);
        var attempt = new MappingCheckoutAttempt(cart.getCartId(), NOW, 240_000);
        entityManager.persist(attempt);
        entityManager.flush();
        return new Fixture(user.getId(), product.getId(), product.getSku(), cart.getCartId(), attempt.getAttemptId());
    }

    private MappingToolStoreOrder createOrder(Fixture fixture, int quantity) {
        var code = "DH-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(java.util.Locale.ROOT);
        long total = Math.multiplyExact(120_000L, quantity);
        var order = new MappingToolStoreOrder(fixture.userId(), code, fixture.attemptId(),
                "Mapping fixture", NOW, MappingPaymentInfo.cash(total + 10_000, 10_000));
        order.addLockedLine(fixture.productId(), fixture.sku(), "Locked tool name", quantity, 120_000);
        order.setPaymentMethod(Cash.CASH);
        return order;
    }

    private int stock(ProductIdentifier productId) {
        return inventory.findByProductIdentifier(productId).orElseThrow().getQuantity().getAmount().intValueExact();
    }

    private void cleanup(Fixture fixture) {
        transactions.executeWithoutResult(status -> {
            // Delete only rows created by this committed fixture, never reset the schema.
            entityManager.remove(entityManager.find(MappingCheckoutAttempt.class, fixture.attemptId()));
            entityManager.remove(entityManager.find(MappingStaffCart.class, fixture.cartId()));
            entityManager.remove(entityManager.find(MappingAccountProfile.class, fixture.userId()));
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
