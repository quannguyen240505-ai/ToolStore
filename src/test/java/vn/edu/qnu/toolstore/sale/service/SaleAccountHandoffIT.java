package vn.edu.qnu.toolstore.sale.service;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.salespointframework.order.Order.OrderIdentifier;
import org.salespointframework.order.OrderManagement;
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
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup;
import vn.edu.qnu.toolstore.inventory.domain.ReceiptState;
import vn.edu.qnu.toolstore.inventory.repository.StockReceiptRepository;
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
    private static final String ORDER_CODE = "X-Test-Order-Code";
    private static final LocalDateTime METADATA_BEFORE = LocalDateTime.of(2000, 1, 1, 0, 0);
    private static final ThreadLocal<FailureProbe> T2_FAILURE = new ThreadLocal<>();
    private static final AtomicReference<StockRace> STOCK_RACE = new AtomicReference<>();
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
    @Autowired StockReceiptRepository receipts;
    private final List<UUID> receiptFixtures = new ArrayList<>();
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
            for (var id : receiptFixtures) {
                receipts.findById(id).ifPresent(receipts::delete);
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
        return saleProduct(5);
    }

    private ToolProduct saleProduct(int quantity) {
        return transactions.execute(status -> {
            var created = catalog.save(new ToolProduct("SALE-" + UUID.randomUUID(), "Kìm kiểm thử",
                    125_000, "Kìm", "Cái", "Fixture", "fixture.png", null, null, null, Map.of(),
                    ProductStatus.ACTIVE));
            inventoryAccess.initializeStock(created);
            var item = inventory.findByProductIdentifier(created.getId()).orElseThrow();
            inventory.save(item.increaseQuantity(Quantity.of(quantity)));
            metadata.findById(created.getId()).orElseThrow().markUpdated(METADATA_BEFORE);
            productFixtures.add(created.getId());
            return created;
        });
    }

    /** G2: lỗi được ném ngay trên luồng T2 thật, sau khi flush ghi xuống MySQL. */
    @ParameterizedTest(name = "G2 rollback tại {0}")
    @EnumSource(FailureStage.class)
    void failureAtEveryWriteStageRollsBackAllEffects(FailureStage stage) throws Exception {
        var staff = register();
        var product = saleProduct();
        var secondProduct = saleProduct();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId(), List.of(
                    new CheckoutLine(product.getId(), product.getSku(), 2, 125_000),
                    new CheckoutLine(secondProduct.getId(), secondProduct.getSku(), 2, 125_000)));
            var response = operation(browser, id, pageOf(id), "confirm", stage);
            assertEquals(204, response.statusCode());
            assertEquals(stage.name(), response.headers().firstValue("X-Test-Fault-Reached").orElseThrow(),
                    "Phải thực sự đến đúng điểm lỗi, không được PASS vì lỗi ở bước trước");
            assertEquals("FAILED", response.headers().firstValue(CHECKOUT_STATE).orElseThrow());
            var orderId = OrderIdentifier.of(response.headers().firstValue("X-Test-Order-Id").orElseThrow());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.FAILED, attempt.getState());
                assertNotNull(attempt.getResult());
                assertNull(attempt.getResult().getOrderId());
                assertEquals(0L, orderCount(id));
                assertEquals(0L, paymentCount(orderId));
                var cart = carts.findById(attempt.getCartId()).orElseThrow();
                assertEquals(2, cart.getVersion());
                assertEquals(2, cart.lines().size());
                for (var pid : List.of(product.getId(), secondProduct.getId())) {
                    assertEquals(5, quantityOf(pid));
                    assertEquals(METADATA_BEFORE, metadata.findById(pid).orElseThrow().getUpdatedAt());
                    var line = cart.lines().stream().filter(item -> pid.equals(item.getProductId())).findFirst().orElseThrow();
                    assertEquals(2, line.getQuantity());
                    assertEquals(125_000L, line.getLastSeenUnitPriceVnd());
                }
            });
            // Giao dịch đã biết rollback: lần xác nhận sau chỉ trả FAILED cũ.
            var replay = operation(browser, id, UUID.randomUUID(), "confirm", null);
            assertEquals("FAILED", replay.headers().firstValue(CHECKOUT_STATE).orElseThrow());
            assertEquals(204, replay.statusCode());
            transactions.executeWithoutResult(status -> {
                assertEquals(0L, orderCount(id));
                assertEquals(0L, paymentCount(orderId));
                assertEquals(5, quantityOf(product.getId()));
                assertEquals(5, quantityOf(secondProduct.getId()));
            });
        }
    }

    /** G3: hai tài khoản/giỏ độc lập, cùng mua hết một lượng tồn cuối. */
    @Test
    void twoStaffCompeteForLastStockOnlyOneOrderCommits() throws Exception {
        var staffA = register();
        var staffB = register();
        var product = saleProduct(2);
        var race = new StockRace(product.getId(), new CyclicBarrier(2), new AtomicInteger());
        assertTrue(STOCK_RACE.compareAndSet(null, race));
        try (var a = new CartSaleBrowser(port); var b = new CartSaleBrowser(port);
                var pool = Executors.newFixedThreadPool(2)) {
            a.login(staffA.getUsername(), PASSWORD);
            b.login(staffB.getUsername(), PASSWORD);
            var firstId = open(staffA, a.sessionId(), product.getId(), product.getSku());
            var secondId = open(staffB, b.sessionId(), product.getId(), product.getSku());
            var firstPage = pageOf(firstId);
            var secondPage = pageOf(secondId);
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            var first = pool.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return operation(a, firstId, firstPage, "confirm", null);
            });
            var second = pool.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return operation(b, secondId, secondPage, "confirm", null);
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            var firstResult = first.get(40, TimeUnit.SECONDS);
            var secondResult = second.get(40, TimeUnit.SECONDS);
            assertEquals(204, firstResult.statusCode());
            assertEquals(204, secondResult.statusCode());
            assertEquals(2, race.arrivals().get(), "Hai T2 phải thực sự gặp nhau trước khóa sản phẩm");
            assertEquals(List.of("COMPLETED", "FAILED"), java.util.stream.Stream.of(firstResult, secondResult)
                    .map(r -> r.headers().firstValue(CHECKOUT_STATE).orElseThrow()).sorted().toList());

            transactions.executeWithoutResult(status -> {
                assertEquals(0, quantityOf(product.getId()));
                assertEquals(1L, orderCount(firstId) + orderCount(secondId));
                for (var id : List.of(firstId, secondId)) {
                    var attempt = attempts.findById(id).orElseThrow();
                    var cart = carts.findById(attempt.getCartId()).orElseThrow();
                    if (attempt.getState() == CheckoutState.COMPLETED) {
                        assertEquals(1L, orderCount(id));
                        assertEquals(1L, paymentCount(attempt.getResult().getOrderId()));
                        assertTrue(cart.lines().isEmpty());
                    } else {
                        assertEquals(CheckoutState.FAILED, attempt.getState());
                        assertEquals(0L, orderCount(id));
                        assertNull(attempt.getResult().getOrderId());
                        assertEquals(1, cart.getVersion());
                        assertEquals(2, cart.lines().getFirst().getQuantity());
                    }
                }
                assertTrue(metadata.findById(product.getId()).orElseThrow().getUpdatedAt().isAfter(METADATA_BEFORE));
            });
        } finally {
            STOCK_RACE.compareAndSet(race, null);
        }
    }

    @Test
    void concurrentReceiptAndSalePreserveStockAndCommittedRecords() throws Exception {
        var manager = register(AccountRoles.MANAGER);
        var staff = register();
        var product = saleProduct();
        try (var inv = new CartSaleBrowser(port); var sale = new CartSaleBrowser(port);
                var pool = Executors.newFixedThreadPool(2)) {
            inv.login(manager.getUsername(), PASSWORD);
            sale.login(staff.getUsername(), PASSWORD);
            var created = inv.postForm("/inventory/receipts", Map.of(),
                    inv.formToken("/inventory/receipts/new"));
            assertEquals(302, created.statusCode());
            String path = java.net.URI.create(created.headers().firstValue("Location").orElseThrow()).getPath();
            UUID receiptId = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
            receiptFixtures.add(receiptId);
            String token = inv.formToken(path);
            assertEquals(302, inv.postForm(path + "/add", Map.of(
                    "product", product.getId().toString(), "quantity", "10"), token).statusCode());
            var id = open(staff, sale.sessionId(), product.getId(), product.getSku());
            var page = pageOf(id);
            var race = new StockRace(product.getId(), new CyclicBarrier(2), new AtomicInteger());
            assertTrue(STOCK_RACE.compareAndSet(null, race));
            try {
                // Hai giao dịch gặp nhau trước khóa PRD, không dùng sleep để giả lập cạnh tranh.
                var receiptResult = pool.submit(() -> inv.postForm(path + "/confirm", Map.of(), token));
                var saleResult = pool.submit(() -> operation(sale, id, page, "confirm", null));
                assertEquals(302, receiptResult.get(40, TimeUnit.SECONDS).statusCode());
                var response = saleResult.get(40, TimeUnit.SECONDS);
                assertEquals(204, response.statusCode());
                assertEquals("COMPLETED", response.headers().firstValue(CHECKOUT_STATE).orElseThrow());
                assertEquals(2, race.arrivals().get());
                transactions.executeWithoutResult(status -> {
                    assertEquals(13, quantityOf(product.getId()));
                    var receipt = receipts.findById(receiptId).orElseThrow();
                    assertEquals(ReceiptState.COMPLETED, receipt.getState());
                    assertEquals(1, receipt.getLines().size());
                    var line = receipt.getLines().getFirst();
                    assertEquals(product.getId(), line.getProductId());
                    assertEquals(10, line.getQuantity());
                    assertTrue(List.of(3, 5).contains(line.getQuantityBefore()));
                    assertEquals(line.getQuantityBefore() + 10, line.getQuantityAfter().intValue());
                    var attempt = attempts.findById(id).orElseThrow();
                    assertEquals(CheckoutState.COMPLETED, attempt.getState());
                    assertEquals(1L, orderCount(id));
                    assertEquals(1L, paymentCount(attempt.getResult().getOrderId()));
                    assertTrue(carts.findById(attempt.getCartId()).orElseThrow().lines().isEmpty());
                });
            } finally {
                STOCK_RACE.compareAndSet(race, null);
            }
        }
    }

    /** G4: bỏ kết quả T1, đăng nhập lại; tra cứu/xác nhận lặp không được tự phục hồi T2. */
    @Test
    void processingWithoutKnownOutcomeRemainsProcessingAcrossNewSession() throws Exception {
        var staff = register();
        var other = register();
        var product = saleProduct();
        try (var initial = new CartSaleBrowser(port); var next = new CartSaleBrowser(port);
                var foreign = new CartSaleBrowser(port)) {
            initial.login(staff.getUsername(), PASSWORD);
            var id = open(staff, initial.sessionId(), product.getId(), product.getSku());
            acceptInRealSession(initial, id);
            initial.logout();
            next.login(staff.getUsername(), PASSWORD);
            foreign.login(other.getUsername(), PASSWORD);
            assertEquals(403, operation(foreign, id, UUID.randomUUID(), "result", null).statusCode());
            for (var op : List.of("result", "confirm", "result")) {
                var reply = operation(next, id, UUID.randomUUID(), op, null);
                assertEquals(204, reply.statusCode());
                assertEquals("PROCESSING", reply.headers().firstValue(CHECKOUT_STATE).orElseThrow());
                assertTrue(reply.headers().firstValue(ORDER_CODE).isEmpty());
            }
            assertStateAndCart(id, CheckoutState.PROCESSING);
            transactions.executeWithoutResult(status -> {
                assertEquals(0L, orderCount(id));
                assertEquals(5, quantityOf(product.getId()));
                assertEquals(METADATA_BEFORE, metadata.findById(product.getId()).orElseThrow().getUpdatedAt());
            });
        }
    }

    /** G4: bỏ phản hồi xác nhận thành công, tra cứu lại từ phiên mới không tạo đơn thứ hai. */
    @Test
    void committedResultCanBeRecoveredWithoutRepeatingSaleAfterSessionEnds() throws Exception {
        var staff = register();
        var product = saleProduct();
        try (var initial = new CartSaleBrowser(port); var next = new CartSaleBrowser(port)) {
            initial.login(staff.getUsername(), PASSWORD);
            var id = open(staff, initial.sessionId(), product.getId(), product.getSku());
            // Không dùng mã đơn từ phản hồi đầu tiên để tra cứu lại.
            assertEquals(204, operation(initial, id, pageOf(id), "confirm", null).statusCode());
            initial.logout();
            next.login(staff.getUsername(), PASSWORD);
            var recovered = operation(next, id, UUID.randomUUID(), "result", null);
            assertEquals(204, recovered.statusCode());
            assertEquals("COMPLETED", recovered.headers().firstValue(CHECKOUT_STATE).orElseThrow());
            var code = recovered.headers().firstValue(ORDER_CODE).orElseThrow();
            var replay = operation(next, id, UUID.randomUUID(), "confirm", null);
            assertEquals(204, replay.statusCode());
            assertEquals("COMPLETED", replay.headers().firstValue(CHECKOUT_STATE).orElseThrow());
            assertEquals(code, replay.headers().firstValue(ORDER_CODE).orElseThrow());
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(code, attempt.getResult().getOrderCode());
                assertEquals(1L, orderCount(id));
                assertEquals(1L, paymentCount(attempt.getResult().getOrderId()));
                assertEquals(3, quantityOf(product.getId()));
                assertTrue(carts.findById(attempt.getCartId()).orElseThrow().lines().isEmpty());
            });
        }
    }

    /** MC-SALE-09: caller nội bộ không được chuyển OPEN/ENDED sang FAILED. */
    @Test
    void markFailedRejectsOpenAndEndedWithoutWritingAnything() throws Exception {
        var staff = register();
        var product = saleProduct();
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(staff.getUsername(), PASSWORD);
            var id = open(staff, browser.sessionId(), product.getId(), product.getSku());
            assertThrows(IllegalStateException.class, () -> finalizer.markFailed(id, "Chưa tiếp nhận T1"));
            transactions.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.OPEN, attempt.getState());
                assertNull(attempt.getAcceptedSecurityVersion());
                assertNull(attempt.getResult());
            });
            browser.logout();
            assertThrows(IllegalStateException.class, () -> finalizer.markFailed(id, "Lượt đã kết thúc"));
            assertStateAndCart(id, CheckoutState.ENDED);
            transactions.executeWithoutResult(status -> {
                assertEquals(0L, orderCount(id));
                assertEquals(5, quantityOf(product.getId()));
                assertEquals(METADATA_BEFORE, metadata.findById(product.getId()).orElseThrow().getUpdatedAt());
            });
        }
    }

    private long orderCount(UUID id) {
        return entityManager.createQuery("select count(o) from ToolStoreOrder o where o.attemptId = :id",
                Long.class).setParameter("id", id).getSingleResult();
    }

    private long paymentCount(OrderIdentifier id) {
        return entityManager.createQuery("select count(e) from OrderPaymentEntry e where e.orderIdentifier = :id",
                Long.class).setParameter("id", id).getSingleResult();
    }

    private int quantityOf(ProductIdentifier id) {
        return inventory.findByProductIdentifier(id).orElseThrow().getQuantity().getAmount().intValueExact();
    }

    private HttpResponse<String> operation(CartSaleBrowser browser, UUID id, UUID page, String operation,
            FailureStage stage) throws Exception {
        var fields = new java.util.HashMap<>(Map.of("testAccept", id.toString(), "testPage", page.toString(),
                "testOperation", operation));
        if (stage != null) fields.put("testFailureStage", stage.name());
        return browser.postForm("/account/password", fields);
    }

    private record StockRace(ProductIdentifier productId, CyclicBarrier barrier, AtomicInteger arrivals) { }

    enum FailureStage { AFTER_ORDER_PERSIST, AFTER_PAYMENT, AFTER_COMPLETE, AFTER_METADATA, AFTER_CART, AFTER_RESULT }

    private static final class FailureProbe {
        private final FailureStage stage;
        private FailureStage reached;
        private OrderIdentifier orderId;

        private FailureProbe(FailureStage stage) { this.stage = stage; }

        void trigger(FailureStage current, ObjectProvider<EntityManager> managers) {
            if (stage != current || reached != null) return;
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            // Flush trước khi ném lỗi để kiểm chứng rollback cả SQL đã thực thi.
            managers.getObject().flush();
            reached = current;
            throw new IllegalStateException("Lỗi fixture T2: " + current);
        }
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
        return open(staff, sessionId, List.of(new CheckoutLine(product, sku, 2, 125_000)));
    }

    private UUID open(UserAccount staff, String sessionId, List<CheckoutLine> lines) {
        return transactions.execute(status -> {
            var cart = new StaffCart(staff.getId());
            lines.forEach(line -> cart.put(new CartLine(line.getProductId(), line.getSku(),
                    line.getQuantity(), line.getUnitPriceVnd())));
            carts.save(cart);
            var attempt = new CheckoutAttempt(cart.getCartId(), staff.getId(), sessionId, UUID.randomUUID(),
                    Instant.parse("2026-12-31T16:59:59Z"), cart.getVersion(), lines);
            attempt.selectMethod(PaymentKind.CASH);
            long total = attempt.getTotalVnd();
            attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(Math.addExact(total, 50_000), 50_000)));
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
    // Không mở route production hoặc thay đổi SecurityConfig của ACC.
    @TestConfiguration(proxyBeanMethods = false)
    static class T1Probe {

        // Advisor chỉ có trong ApplicationContext test; không thêm seam hay dependency ở production.
        @Bean
        @org.springframework.context.annotation.Role(BeanDefinition.ROLE_INFRASTRUCTURE)
        static DefaultPointcutAdvisor saleWriteFaultAdvisor(ObjectProvider<EntityManager> managers) {
            var pointcut = new StaticMethodMatcherPointcut() {
                @Override
                public boolean matches(java.lang.reflect.Method method, Class<?> targetClass) {
                    String name = method.getName();
                    return (OrderManagement.class.isAssignableFrom(targetClass)
                                    && (name.equals("payOrder") || name.equals("completeOrder")))
                            || (InventoryStockAccess.class.isAssignableFrom(targetClass) && name.equals("recordStockChange"))
                            || (StaffCartRepository.class.isAssignableFrom(targetClass) && name.equals("save"))
                            || (CheckoutAttemptRepository.class.isAssignableFrom(targetClass) && name.equals("save"))
                            || (SaleStockGuard.class.isAssignableFrom(targetClass) && name.equals("lockAndValidate"))
                            || (InventoryProductLookup.class.isAssignableFrom(targetClass) && name.equals("lockProduct"));
                }
            };
            return new DefaultPointcutAdvisor(pointcut, (MethodInterceptor) invocation -> {
                String name = invocation.getMethod().getName();
                Object argument = invocation.getArguments()[0];
                var race = STOCK_RACE.get();
                if (race != null && name.equals("lockAndValidate") && argument instanceof List<?> lines
                        && lines.stream().anyMatch(line -> line instanceof CheckoutLine item
                                && race.productId().equals(item.getProductId()))) {
                    // Cả hai T2 đã khóa tài khoản/giỏ/lượt riêng, chưa khóa sản phẩm.
                    race.arrivals().incrementAndGet();
                    race.barrier().await(10, TimeUnit.SECONDS);
                }
                if (race != null && name.equals("lockProduct") && race.productId().equals(argument)) {
                    race.arrivals().incrementAndGet();
                    race.barrier().await(10, TimeUnit.SECONDS);
                }
                var fault = T2_FAILURE.get();
                if (fault == null || fault.reached != null) return invocation.proceed();
                if (name.equals("payOrder") && argument instanceof ToolStoreOrder order) {
                    fault.orderId = order.getId();
                    fault.trigger(FailureStage.AFTER_ORDER_PERSIST, managers);
                }
                Object result = invocation.proceed();
                if (name.equals("payOrder") && argument instanceof ToolStoreOrder) {
                    fault.trigger(FailureStage.AFTER_PAYMENT, managers);
                } else if (name.equals("completeOrder") && argument instanceof ToolStoreOrder) {
                    fault.trigger(FailureStage.AFTER_COMPLETE, managers);
                } else if (name.equals("recordStockChange")) {
                    fault.trigger(FailureStage.AFTER_METADATA, managers);
                } else if (argument instanceof StaffCart cart && cart.lines().isEmpty()) {
                    fault.trigger(FailureStage.AFTER_CART, managers);
                } else if (argument instanceof CheckoutAttempt attempt && attempt.getState() == CheckoutState.COMPLETED) {
                    fault.trigger(FailureStage.AFTER_RESULT, managers);
                }
                return result;
            });
        }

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
                                String operation = request.getParameter("testOperation");
                                if (operation != null) {
                                    String stage = request.getParameter("testFailureStage");
                                    var fault = stage == null ? null : new FailureProbe(FailureStage.valueOf(stage));
                                    try {
                                        if (fault != null) T2_FAILURE.set(fault);
                                        var result = switch (operation) {
                                            case "confirm" -> checkout.confirm(current, page, UUID.fromString(id));
                                            case "result" -> checkout.result(current, UUID.fromString(id));
                                            default -> throw new IllegalArgumentException("Phép thử không hợp lệ");
                                        };
                                        response.setHeader(CHECKOUT_STATE, result.getState().name());
                                        if (result.getOrderCode() != null) response.setHeader(ORDER_CODE, result.getOrderCode());
                                        if (fault != null && fault.reached != null) {
                                            response.setHeader("X-Test-Fault-Reached", fault.reached.name());
                                            response.setHeader("X-Test-Order-Id", fault.orderId.toString());
                                        }
                                        response.setStatus(204);
                                    } finally {
                                        T2_FAILURE.remove();
                                    }
                                    return false;
                                }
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
