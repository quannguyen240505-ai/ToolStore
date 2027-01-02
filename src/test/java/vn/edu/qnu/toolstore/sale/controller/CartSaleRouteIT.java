package vn.edu.qnu.toolstore.sale.controller;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.persistence.EntityManager;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.javamoney.moneta.Money;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.salespointframework.accountancy.OrderPaymentEntry;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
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
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.cart.support.CartSaleBrowser;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

/** Kiểm chứng controller thật với ACC/PRD/INV/Salespoint, không dùng route fixture. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class CartSaleRouteIT {

    private static final String PASSWORD = "local-route-fixture";
    private final List<UserAccountIdentifier> accounts = new ArrayList<>();
    private final List<ProductIdentifier> products = new ArrayList<>();

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired StaffCartRepository carts;
    @Autowired ToolProductCatalog catalog;
    @Autowired InventoryStockAccess stock;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired InventoryMetadataRepository metadata;

    @BeforeEach
    void dedicatedSchema() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
    }

    @AfterEach
    void removeOnlyOwnFixtures() {
        transactions.executeWithoutResult(tx -> {
            for (var owner : accounts) {
                var attempts = em.createQuery("select a from CheckoutAttempt a where a.ownerId = :owner",
                        CheckoutAttempt.class).setParameter("owner", owner).getResultList();
                for (var attempt : attempts) {
                    var orders = em.createQuery("select o from ToolStoreOrder o where o.attemptId = :id",
                            ToolStoreOrder.class).setParameter("id", attempt.getAttemptId()).getResultList();
                    for (var order : orders) {
                        em.createQuery("select e from OrderPaymentEntry e where e.orderIdentifier = :id",
                                OrderPaymentEntry.class).setParameter("id", order.getId()).getResultList()
                                .forEach(em::remove);
                        em.remove(order);
                    }
                    em.flush();
                    em.remove(attempt);
                }
                em.flush();
                carts.findByOwnerId(owner).ifPresent(cart -> {
                    em.createQuery("delete from CartMutationReceipt r where r.cartId = :id")
                            .setParameter("id", cart.getCartId()).executeUpdate();
                    em.remove(cart);
                });
                em.flush();
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", owner.toString());
                users.get(owner).ifPresent(users::delete);
            }
            for (var id : products) {
                metadata.deleteById(id);
                inventory.findByProductIdentifier(id).ifPresent(inventory::delete);
                em.flush();
                catalog.findById(id).ifPresent(catalog::delete);
            }
        });
    }

    @Test
    void realRoutesRespectRoleCsrfReplayAndServerGeneratedTransfer() throws Exception {
        var staff = register(AccountRoles.STAFF);
        var owner = register(AccountRoles.OWNER);
        var manager = register(AccountRoles.MANAGER);
        var product = product();
        try (var a = new CartSaleBrowser(port); var o = new CartSaleBrowser(port);
                var m = new CartSaleBrowser(port); var guest = new CartSaleBrowser(port)) {
            assertEquals(403, guest.get("/cart").statusCode());
            o.login(owner.getUsername(), PASSWORD);
            m.login(manager.getUsername(), PASSWORD);
            for (var forbidden : List.of(o, m)) {
                assertEquals(403, forbidden.get("/cart").statusCode());
                assertEquals(403, forbidden.postForm("/sale/prepare", Map.of(),
                        forbidden.formToken("/account/password")).statusCode());
            }
            a.login(staff.getUsername(), PASSWORD);
            var token = a.formToken("/account/password");
            var cart = a.get("/cart?keyword=" + encode(product.getSku()));
            assertEquals(200, cart.statusCode());
            assertTrue(cart.body().contains(product.getSku()));
            assertTrue(cart.body().contains("Giỏ hàng đang trống"), "Giỏ fixture ban đầu không rỗng");
            var cmd = Map.of("requestId", UUID.randomUUID().toString(), "version", hidden(cart.body(), "version"),
                    "action", "ADD", "productId", product.getId().toString(), "quantity", "1");
            assertEquals(403, a.postForm("/cart/mutate", cmd, "invalid-csrf").statusCode());
            for (int i = 0; i < 2; i++) {
                var mutation = a.postForm("/cart/mutate", cmd, token);
                assertEquals(302, mutation.statusCode());
                assertEquals(200, a.get(location(mutation)).statusCode());
            }
            transactions.executeWithoutResult(tx -> assertEquals(1,
                    carts.findByOwnerId(staff.getId()).orElseThrow().lines().getFirst().getQuantity()));
            var preparation = a.postForm("/sale/prepare", Map.of(), token);
            assertEquals(302, preparation.statusCode());
            var preview = a.get(location(preparation));
            assertEquals(200, preview.statusCode());
            assertTrue(preview.body().contains("name=\"previewId\""), () -> "Thiếu preview sau redirect: " +
                    preview.body().replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").substring(0, Math.min(800,
                            preview.body().replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").length())));
            var page = hidden(preview.body(), "pageId");
            var start = a.postForm("/sale/start", Map.of("pageId", page,
                    "previewId", hidden(preview.body(), "previewId")), token);
            assertEquals(302, start.statusCode());
            var paymentPage = a.get(location(start));
            assertEquals(200, paymentPage.statusCode());
            var attempt = hidden(paymentPage.body(), "attemptId");
            var form = Map.of("pageId", page, "attemptId", attempt);
            var method = new java.util.HashMap<>(form);
            method.put("method", "BANK_TRANSFER");
            var selected = a.postForm("/sale/method", method, token);
            assertEquals(302, selected.statusCode());
            assertEquals(200, a.get(location(selected)).statusCode());
            var accepted = a.postForm("/sale/transfer", form, token);
            assertEquals(200, accepted.statusCode());
            assertTrue(accepted.body().contains("Giao dịch mô phỏng thành công"));
            var refPattern = Pattern.compile("MP-[0-9a-f-]{36}");
            var code = refPattern.matcher(accepted.body());
            assertTrue(code.find());
            var bankCode = code.group();
            transactions.executeWithoutResult(tx -> {
                var checkout = em.find(CheckoutAttempt.class, UUID.fromString(attempt));
                assertEquals(CheckoutState.OPEN, checkout.getState());
                assertEquals(bankCode, checkout.getPayment().getTransferCode());
                assertNull(checkout.getPayment().getCashGivenVnd());
                assertNull(checkout.getPayment().getChangeVnd());
                assertEquals(125_000L, checkout.getTotalVnd());
                assertEquals(125_000L, checkout.lines().getFirst().getUnitPriceVnd());
                assertNull(checkout.getResult());
                assertEquals(0L, em.createQuery("select count(o) from ToolStoreOrder o where o.attemptId = :id", Long.class)
                        .setParameter("id", checkout.getAttemptId()).getSingleResult());
                assertEquals(5, quantity(product.getId()));
                assertEquals(1, carts.findByOwnerId(staff.getId()).orElseThrow().lines().getFirst().getQuantity());
            });
            var repeated = a.postForm("/sale/transfer", form, token);
            assertEquals(200, repeated.statusCode());
            assertTrue(repeated.body().contains(bankCode));
            var confirmed = a.postForm("/sale/confirm", form, token);
            assertEquals(302, confirmed.statusCode());
            var result = a.get(location(confirmed));
            assertEquals(200, result.statusCode());
            assertTrue(result.body().contains("Bán hàng thành công"));
            assertTrue(result.body().contains(bankCode));
            assertEquals(302, a.postForm("/sale/confirm", form, token).statusCode());
            assertEquals(403, o.get(location(confirmed)).statusCode());
            assertEquals(403, a.get("/sale/not-exposed").statusCode());
            transactions.executeWithoutResult(tx -> {
                var checkout = em.find(CheckoutAttempt.class, UUID.fromString(attempt));
                assertEquals(CheckoutState.COMPLETED, checkout.getState());
                var order = em.find(ToolStoreOrder.class, checkout.getResult().getOrderId());
                assertEquals(bankCode, order.getPaymentInfo().getTransferCode());
                assertEquals(PaymentKind.BANK_TRANSFER, order.getPaymentInfo().getMethod());
                assertEquals(125_000L, order.getTotal().getNumber().longValueExact());
                assertEquals(1L, paymentCount(order));
                assertEquals(4, quantity(product.getId()));
                assertTrue(carts.findByOwnerId(staff.getId()).orElseThrow().lines().isEmpty());
            });
        }
        verifyCompletedSalesInOrd(staff, product, 1);
    }

    // Kiểm thử Chrome là acceptance QA bổ sung; CI bắt buộc chạy, local bật rõ ràng khi đã có ChromeDriver.
    static boolean chromeQaEnabled() {
        return "true".equals(System.getenv("GITHUB_ACTIONS")) || "true".equals(System.getenv("TOOLSTORE_CHROME_QA"));
    }

    @Test
    @EnabledIf("chromeQaEnabled")
    void chromeExercisesRealCartCashAndTransferFlows() throws Exception {
        var staff = register(AccountRoles.STAFF);
        var product = product();
        transactions.executeWithoutResult(tx -> {
            assertTrue(carts.findByOwnerId(staff.getId()).isEmpty(), "Fixture Chrome phải là STAFF mới");
            assertEquals(5, quantity(product.getId()));
        });
        var process = new ProcessBuilder("python3", "src/test/resources/qa/cart_sale_chrome.py",
                "http://127.0.0.1:" + port, staff.getUsername(), PASSWORD,
                product.getSku(), product.getId().toString())
                .redirectErrorStream(true).redirectOutput(Path.of("target/failsafe-reports/cart-sale-chrome.log").toFile()).start();
        try {
            // Python: 100s gồm startup 30s + thao tác; tối đa 2s diagnostic, 2s đóng session,
            // 10s dừng driver và 5s cleanup profile. 125s là watchdog giữ khoảng đệm 6s.
            assertTrue(process.waitFor(125, TimeUnit.SECONDS), "Chrome QA vượt thời hạn");
            assertEquals(0, process.exitValue(), () -> {
                try { return java.nio.file.Files.readString(Path.of("target/failsafe-reports/cart-sale-chrome.log")); }
                catch (java.io.IOException ex) { return "Không đọc được log Chrome QA"; }
            });
            System.out.println(java.nio.file.Files.readString(Path.of("target/failsafe-reports/cart-sale-chrome.log")));
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
        transactions.executeWithoutResult(tx -> {
            var attempts = em.createQuery("select a from CheckoutAttempt a where a.ownerId = :owner",
                    CheckoutAttempt.class).setParameter("owner", staff.getId()).getResultList();
            var completed = attempts.stream().filter(a -> a.getState() == CheckoutState.COMPLETED).toList();
            assertEquals(2, completed.size());
            var orders = completed.stream().map(a -> em.find(ToolStoreOrder.class, a.getResult().getOrderId())).toList();
            assertEquals(2L, orders.stream().map(ToolStoreOrder::getOrderCode).distinct().count());
            assertEquals(List.of("BANK_TRANSFER", "CASH"), orders.stream()
                    .map(o -> o.getPaymentInfo().getMethod().name()).sorted().toList());
            for (var order : orders) {
                assertEquals(125_000L, order.getTotal().getNumber().longValueExact());
                assertEquals(1L, paymentCount(order));
                assertEquals("Nhân viên kiểm thử", order.getSellerNameSnapshot());
            }
            assertEquals(3, quantity(product.getId()));
            assertTrue(carts.findByOwnerId(staff.getId()).orElseThrow().lines().isEmpty());
        });
        verifyCompletedSalesInOrd(staff, product, 2);
    }

    /** Issue #21: ORD đọc các đơn thực sự được tạo qua SALE, không tạo Order fixture riêng. */
    private void verifyCompletedSalesInOrd(UserAccount staff, ToolProduct product, int expectedCount) throws Exception {
        var snapshots = transactions.execute(tx -> {
            var attempts = em.createQuery("select a from CheckoutAttempt a where a.ownerId = :owner",
                    CheckoutAttempt.class).setParameter("owner", staff.getId()).getResultList();
            var completed = attempts.stream().filter(a -> a.getState() == CheckoutState.COMPLETED).toList();
            assertEquals(expectedCount, completed.size());
            var sold = completed.stream().map(a -> {
                var order = em.find(ToolStoreOrder.class, a.getResult().getOrderId());
                assertNotNull(order);
                return new SoldOrder(order.getOrderCode(), order.getSellerNameSnapshot(),
                        order.getPaymentInfo().getMethod(), order.getPaymentInfo().getTransferCode());
            }).toList();

            // Chỉ thay đổi fixture sau commit để kiểm tra ORD không đọc giá/tên hiện hành.
            var changed = catalog.findById(product.getId()).orElseThrow();
            changed.setName("Tên dụng cụ sau bán");
            changed.setPrice(Money.of(999_000, "VND"));
            catalog.save(changed);
            var profile = profiles.findById(staff.getId()).orElseThrow();
            profile.updateContact("Tên nhân viên sau bán", profile.phone());
            profiles.save(profile);
            return sold;
        });
        assertNotNull(snapshots);
        var other = register(AccountRoles.STAFF);
        var manager = register(AccountRoles.MANAGER);
        var owner = register(AccountRoles.OWNER);
        try (var seller = new CartSaleBrowser(port); var outsider = new CartSaleBrowser(port);
                var management = new CartSaleBrowser(port); var ownership = new CartSaleBrowser(port)) {
            seller.login(staff.getUsername(), PASSWORD);
            outsider.login(other.getUsername(), PASSWORD);
            management.login(manager.getUsername(), PASSWORD);
            ownership.login(owner.getUsername(), PASSWORD);
            var history = seller.get("/orders");
            assertEquals(200, history.statusCode());
            assertEquals(expectedCount, history.body().split("data-order-row", -1).length - 1);
            var foreignHistory = outsider.get("/orders");
            assertEquals(200, foreignHistory.statusCode());
            for (var sold : snapshots) {
                assertTrue(history.body().contains(sold.code()));
                assertFalse(foreignHistory.body().contains(sold.code()));
                for (var allowed : List.of(seller, management, ownership)) {
                    var detail = allowed.get("/orders/" + sold.code());
                    assertEquals(200, detail.statusCode());
                    assertTrue(detail.body().contains("data-order-detail"));
                    assertTrue(detail.body().contains(sold.code()));
                    assertTrue(detail.body().contains("<dd>" + sold.sellerName() + "</dd>"));
                    assertTrue(detail.body().contains("Kìm kiểm thử giao diện"));
                    assertTrue(detail.body().contains(product.getSku()));
                    assertTrue(detail.body().contains("125.000"));
                    assertFalse(detail.body().contains("999.000"));
                    assertFalse(detail.body().contains("Tên dụng cụ sau bán"));
                    assertEquals("no-store", detail.headers().firstValue("Cache-Control").orElseThrow());
                    if (sold.method() == PaymentKind.BANK_TRANSFER) {
                        assertTrue(detail.body().contains("Chuyển khoản mô phỏng"));
                        assertTrue(detail.body().contains(sold.transferCode()));
                    } else {
                        assertEquals(PaymentKind.CASH, sold.method());
                        assertTrue(detail.body().contains("Tiền mặt"));
                        assertTrue(detail.body().contains("150.000"));
                        assertTrue(detail.body().contains("25.000"));
                    }
                    var lookup = allowed.get("/orders/lookup?code=" + sold.code());
                    assertEquals(200, lookup.statusCode());
                    assertTrue(lookup.body().contains("data-order-detail"));
                }
                assertEquals(403, outsider.get("/orders/" + sold.code()).statusCode());
                var restricted = outsider.get("/orders/lookup?code=" + sold.code());
                assertEquals(200, restricted.statusCode());
                var summary = Pattern.compile("(?s)data-order-summary[^>]*>(.*?)</section>").matcher(restricted.body());
                assertTrue(summary.find());
                assertEquals(4, summary.group(1).split("<dt>", -1).length - 1);
                assertTrue(summary.group(1).contains(sold.code()));
                assertTrue(summary.group(1).contains("125.000"));
                assertFalse(restricted.body().contains("data-order-detail"));
                assertFalse(restricted.body().contains(product.getSku()));
                assertFalse(restricted.body().contains("Kìm kiểm thử giao diện"));
                assertFalse(summary.group(1).contains(sold.sellerName()));
                if (sold.transferCode() != null) {
                    assertFalse(restricted.body().contains(sold.transferCode()));
                }
            }
        }
        System.out.println("ISSUE 21 CART/SALE -> ORD PASS: " + expectedCount + " đơn thực, snapshot và RBAC");
    }

    private record SoldOrder(String code, String sellerName, PaymentKind method, String transferCode) {
    }

    private UserAccount register(Role role) {
        var unique = UUID.randomUUID().toString();
        return transactions.execute(tx -> {
            var user = users.create("route-" + unique, UnencryptedPassword.of(PASSWORD), unique + "@fixture.test", role);
            accounts.add(user.getId());
            profiles.save(AccountProfileFixtures.profile(user, unique, false));
            return user;
        });
    }

    private ToolProduct product() {
        return transactions.execute(tx -> {
            var product = catalog.save(new ToolProduct("WEB-" + UUID.randomUUID().toString().substring(0, 8), "Kìm kiểm thử giao diện",
                    125_000, "Kìm", "Cái", "Fixture", "fixture.png", null, null, null, Map.of(), ProductStatus.ACTIVE));
            products.add(product.getId());
            stock.initializeStock(product);
            var item = inventory.findByProductIdentifier(product.getId()).orElseThrow();
            inventory.save(item.increaseQuantity(Quantity.of(5)));
            metadata.findById(product.getId()).orElseThrow().markUpdated(LocalDateTime.of(2000, 1, 1, 0, 0));
            return product;
        });
    }

    private long paymentCount(ToolStoreOrder order) {
        return em.createQuery("select count(e) from OrderPaymentEntry e where e.orderIdentifier = :id", Long.class)
                .setParameter("id", order.getId()).getSingleResult();
    }

    private int quantity(ProductIdentifier id) {
        return inventory.findByProductIdentifier(id).orElseThrow().getQuantity().getAmount().intValueExact();
    }

    private static String hidden(String html, String name) {
        var matcher = Pattern.compile("name=\"" + Pattern.quote(name) + "\"[^>]*value=\"([^\"]+)\"").matcher(html);
        assertTrue(matcher.find(), "Thiếu trường form " + name);
        return matcher.group(1);
    }

    private static String location(java.net.http.HttpResponse<?> response) {
        var uri = URI.create(response.headers().firstValue("Location").orElseThrow());
        return uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
