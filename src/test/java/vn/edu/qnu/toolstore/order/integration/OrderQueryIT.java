package vn.edu.qnu.toolstore.order.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.accountancy.OrderPaymentEntry;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.salespointframework.order.Order;
import org.salespointframework.order.OrderManagement;
import org.salespointframework.quantity.Quantity;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.cart.support.CartSaleBrowser;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class OrderQueryIT {
    private static final String PASSWORD = "local-order-fixture";
    private final List<UserAccountIdentifier> accounts = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();
    private final List<ProductIdentifier> products = new ArrayList<>();
    @LocalServerPort
    int port;
    @Autowired
    UserAccountManagement users;
    @Autowired
    AccountProfileRepository profiles;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    EntityManager em;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ToolProductCatalog catalog;
    @Autowired
    InventoryStockAccess stock;
    @Autowired
    UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired
    InventoryMetadataRepository metadata;
    @Autowired
    OrderManagement<Order> orders;

    @AfterEach
    void cleanup() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        transactions.executeWithoutResult(status -> {
            for (var attempt : attempts) {
                var matches = em.createQuery("select o from ToolStoreOrder o where o.attemptId = :id", ToolStoreOrder.class)
                        .setParameter("id", attempt).getResultList();
                for (var order : matches) {
                    em.createQuery("select e from OrderPaymentEntry e where e.orderIdentifier = :id", OrderPaymentEntry.class)
                            .setParameter("id", order.getId()).getResultList().forEach(em::remove);
                    em.remove(order);
                }
            }
            em.flush();
            for (var pid : products) {
                metadata.deleteById(pid);
                inventory.findByProductIdentifier(pid).ifPresent(inventory::delete);
                em.flush();
                catalog.findById(pid).ifPresent(catalog::delete);
            }
            for (var id : accounts) {
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", id.toString());
                users.get(id).ifPresent(users::delete);
            }
        });
    }

    @Test
    void scopedHistoryPaginationSnapshotAndExactLookup() throws Exception {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        var a = register(AccountRoles.STAFF);
        var b = register(AccountRoles.STAFF);
        var manager = register(AccountRoles.MANAGER);
        var product = product();
        var codes = new ArrayList<String>();
        var time = Instant.parse("2026-12-31T18:00:00Z");
        for (int i = 0; i < 11; i++) {
            codes.add(order(a, product, time.plusSeconds(i), true, false));
        }
        var foreign = order(b, product, time.plusSeconds(100), true, true);
        var open = order(a, product, time.plusSeconds(200), false, false);
        transactions.executeWithoutResult(status -> {
            var changed = catalog.findById(product.getId()).orElseThrow();
            changed.setName("Tên hiện hành không được đọc");
            catalog.save(changed);
        });
        try (var staff = new CartSaleBrowser(port); var other = new CartSaleBrowser(port);
                var admin = new CartSaleBrowser(port); var anonymous = new CartSaleBrowser(port)) {
            staff.login(a.getUsername(), PASSWORD);
            other.login(b.getUsername(), PASSWORD);
            admin.login(manager.getUsername(), PASSWORD);
            assertEquals(403, anonymous.get("/orders").statusCode());

            var first = staff.get("/orders");
            assertEquals(200, first.statusCode());
            assertEquals(10, first.body().split("data-order-row", -1).length - 1);
            assertTrue(first.body().indexOf(codes.get(10)) < first.body().indexOf(codes.get(9)));
            assertFalse(first.body().contains(codes.getFirst()));
            assertFalse(first.body().contains(foreign));
            assertFalse(first.body().contains(open));
            var second = staff.get("/orders?page=2");
            assertEquals(200, second.statusCode());
            assertTrue(second.body().contains(codes.getFirst()));
            assertEquals(1, second.body().split("data-order-row", -1).length - 1);
            assertEquals(200, staff.get("/orders?page=999").statusCode());
            assertEquals(400, staff.get("/orders?page=0").statusCode());
            assertEquals(400, staff.get("/orders?page=abc").statusCode());

            var detail = staff.get("/orders/" + codes.getFirst());
            assertEquals(200, detail.statusCode());
            assertTrue(detail.body().contains("Tên snapshot ORD"));
            assertTrue(detail.body().contains("Người bán snapshot ORD"));
            assertTrue(detail.body().contains("Tiền khách đưa"));
            assertTrue(detail.body().contains("100.000"));
            assertTrue(detail.body().contains("01/01/2027 01:00"));
            assertFalse(detail.body().contains("Tên hiện hành không được đọc"));
            assertEquals("no-store", detail.headers().firstValue("Cache-Control").orElseThrow());
            assertEquals(403, staff.get("/orders/" + foreign).statusCode());
            assertEquals(404, staff.get("/orders/" + open).statusCode());

            var restricted = staff.get("/orders/lookup?code=" + foreign);
            assertEquals(200, restricted.statusCode());
            assertTrue(restricted.body().contains("data-order-summary"));
            assertTrue(restricted.body().contains(foreign));
            assertFalse(restricted.body().contains("data-order-detail"));
            assertFalse(restricted.body().contains("Tên snapshot ORD"));
            assertFalse(restricted.body().contains("Người bán snapshot ORD"));
            assertFalse(restricted.body().contains("TRANSFER-ORD-FIXTURE"));
            var full = admin.get("/orders/lookup?code=" + foreign);
            assertEquals(200, full.statusCode());
            assertTrue(full.body().contains("data-order-detail"));
            assertTrue(full.body().contains("TRANSFER-ORD-FIXTURE"));
            assertEquals(200, admin.get("/orders/" + foreign).statusCode());

            assertEquals(400, staff.get("/orders/lookup?code=bad").statusCode());
            assertEquals(404, staff.get("/orders/lookup?code=" + open).statusCode());
            for (int i = 0; i < 7; i++) {
                assertEquals(400, staff.get("/orders/lookup?code=").statusCode());
            }
            assertEquals(429, staff.get("/orders/lookup?code=" + foreign).statusCode());
            assertEquals(200, staff.get("/orders").statusCode());
            assertEquals(200, other.get("/orders/lookup?code=" + foreign).statusCode());
        }
    }

    private UserAccount register(Role role) {
        String unique = UUID.randomUUID().toString();
        return transactions.execute(status -> {
            var account = users.create("ord-" + unique, UnencryptedPassword.of(PASSWORD), unique + "@fixture.test", role);
            accounts.add(account.getId());
            profiles.save(AccountProfileFixtures.profile(account, unique, false));
            return account;
        });
    }

    private ToolProduct product() {
        return transactions.execute(status -> {
            var created = catalog.save(new ToolProduct("ORD-" + UUID.randomUUID(), "Tên sản phẩm hiện hành",
                    125_000, "Kìm", "Cái", "Fixture", "fixture.png", null, null, null, Map.of(), ProductStatus.ACTIVE));
            products.add(created.getId());
            stock.initializeStock(created);
            var item = inventory.findByProductIdentifier(created.getId()).orElseThrow();
            inventory.save(item.increaseQuantity(Quantity.of(30)));
            return created;
        });
    }

    private String order(UserAccount account, ToolProduct product, Instant time, boolean complete, boolean transfer) {
        return transactions.execute(status -> {
            UUID attempt = UUID.randomUUID();
            attempts.add(attempt);
            String code = "DH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            var order = new ToolStoreOrder(attempt, code, account.getId(), "Người bán snapshot ORD", time,
                    transfer ? PaymentInfo.transfer("TRANSFER-ORD-FIXTURE") : PaymentInfo.cash(150_000, 50_000));
            order.addLockedLine(new CheckoutLine(product.getId(), product.getSku(), 1, 100_000), "Tên snapshot ORD");
            em.persist(order);
            if (complete) {
                assertTrue(orders.payOrder(order));
                orders.completeOrder(order);
                assertTrue(order.isCompleted());
            }
            return code;
        });
    }
}
