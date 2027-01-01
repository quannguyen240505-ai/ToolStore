package vn.edu.qnu.toolstore.inventory.integration;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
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
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.inventory.StockStatus;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class InventoryQueryIT {

    private static final String PASSWORD = "fixture-inv-password";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private final List<ProductIdentifier> productFixtures = new ArrayList<>();
    private final List<UserAccountIdentifier> accountFixtures = new ArrayList<>();
    private final String prefix = "INV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired ToolProductCatalog catalog;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired InventoryMetadataRepository metadata;
    @Autowired InventoryStockAccess stock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanFixtures() {
        for (var pid : productFixtures) {
            transactions.executeWithoutResult(status -> {
                metadata.findById(pid).ifPresent(metadata::delete);
                inventory.findByProductIdentifier(pid).ifPresent(inventory::delete);
                catalog.findById(pid).ifPresent(catalog::delete);
            });
        }
        for (var uid : accountFixtures) {
            transactions.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", uid.toString());
                users.get(uid).ifPresent(users::delete);
            });
        }
    }

    @Test
    void rendersAuthorizedStockAndAlertsWithSearchAndPaging() throws Exception {
        // Fixture: tồn thấp, hết hàng, tồn bình thường và hàng ngừng kinh doanh.
        create("01", prefix + " Thấp", true, 3);
        create("02", "Hết", true, 0);
        create("03", "Ngừng", false, 0);
        for (int i = 4; i <= 12; i++) {
            create("%02d".formatted(i), "Bình thường", true, 8);
        }

        var query = "/inventory?keyword=" + prefix;
        try (var manager = login(AccountRoles.MANAGER, false);
                var owner = login(AccountRoles.OWNER, false);
                var staff = login(AccountRoles.STAFF, false);
                var temporary = login(AccountRoles.STAFF, true);
                var guest = HttpClient.newHttpClient()) {
            assertEquals(403, get(guest, query).statusCode());
            assertTrue(get(manager, "/").body().contains("href=\"/inventory\""));
            assertTrue(get(owner, "/products?keyword=" + prefix).body().contains("href=\"/inventory\""));
            assertTrue(get(staff, "/").body().contains("href=\"/inventory\""));

            var first = get(manager, query);
            assertEquals(200, first.statusCode());
            assertTrue(first.body().contains(prefix + "-03"));
            assertTrue(first.body().contains("Ngưỡng cảnh báo"));
            assertTrue(first.body().contains("Trang 1 / 2"));
            assertFalse(first.body().contains(prefix + "-11"));
            var nameSearch = get(manager, "/inventory?keyword=" + enc(prefix.toLowerCase(java.util.Locale.ROOT) + " THẤP"));
            assertEquals(200, nameSearch.statusCode());
            assertTrue(nameSearch.body().contains(prefix + "-01"));
            var second = get(manager, query + "&page=2");
            assertEquals(200, second.statusCode());
            assertTrue(second.body().contains(prefix + "-11"));
            assertFalse(second.body().contains(prefix + "-01"));

            var alerts = get(owner, query + "&view=alert");
            assertEquals(200, alerts.statusCode());
            assertTrue(alerts.body().contains(prefix + "-02"));
            assertTrue(alerts.body().contains(prefix + "-01"));
            assertTrue(alerts.body().indexOf(prefix + "-02") < alerts.body().indexOf(prefix + "-01"));
            assertFalse(alerts.body().contains(prefix + "-03"));
            assertFalse(alerts.body().contains(prefix + "-04"));

            var staffList = get(staff, query);
            assertEquals(200, staffList.statusCode());
            assertTrue(staffList.body().contains(prefix + "-02"));
            assertFalse(staffList.body().contains(prefix + "-03"));
            assertFalse(staffList.body().contains("Ngưỡng cảnh báo"));
            assertFalse(staffList.body().contains("Cảnh báo tồn kho"));
            assertFalse(staffList.body().contains("stock-detail-"));
            assertEquals(403, get(staff, query + "&view=alert").statusCode());
            var absent = get(staff, "/inventory?keyword=" + prefix + "-03");
            assertEquals(200, absent.statusCode());
            assertTrue(absent.body().contains("Không tìm thấy sản phẩm."));
            assertEquals(400, get(manager, query + "&page=0").statusCode());
            var restricted = get(temporary, query);
            assertEquals(302, restricted.statusCode());
            assertTrue(restricted.headers().firstValue("Location").orElseThrow()
                    .endsWith("/account/password?restricted"));

            // Không cho ghi trực tiếp số lượng qua POST /inventory.
            var csrf = csrf(first.body());
            var write = manager.send(HttpRequest.newBuilder(uri("/inventory"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("_csrf=" + enc(csrf))).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(403, write.statusCode());
        }
    }

    @Test
    void reportsMissingStockMetadataWithoutInventingAnEmptyResult() throws Exception {
        var id = create("01", "Thiếu metadata", true, 0);
        transactions.executeWithoutResult(s -> metadata.deleteById(id));
        try (var manager = login(AccountRoles.MANAGER, false)) {
            var failed = get(manager, "/inventory?keyword=" + prefix);
            assertEquals(503, failed.statusCode());
            assertTrue(failed.body().contains("Không thể truy xuất dữ liệu tồn kho."));
            assertFalse(failed.body().contains("Không tìm thấy sản phẩm."));
            assertFalse(failed.body().contains(prefix + "-01"));
        }
    }

    @Test
    void updatesThresholdForManagerAndOwnerWithoutChangingQuantity() throws Exception {
        var id = create("01", "Đổi ngưỡng", true, 3);
        var zero = create("02", "Hết hàng", true, 0);
        var inactive = create("03", "Ngừng", false, 2);
        var oldTime = LocalDateTime.of(2000, 1, 1, 0, 0);
        transactions.executeWithoutResult(s -> metadata.findById(id).orElseThrow().markUpdated(oldTime));
        try (var manager = login(AccountRoles.MANAGER, false);
                var owner = login(AccountRoles.OWNER, false);
                var staff = login(AccountRoles.STAFF, false)) {
            String query = "/inventory?keyword=" + prefix;
            var page = get(manager, query);
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("action=\"" + thresholdPath(id) + "\""));
            assertFalse(page.body().contains("action=\"" + thresholdPath(inactive) + "\""));
            assertFalse(get(staff, query).body().contains(thresholdPath(id)));
            var updated = post(manager, thresholdPath(id), "value=0", csrf(page.body()));
            assertEquals(302, updated.statusCode());
            assertTrue(updated.headers().firstValue("Location").orElseThrow().endsWith("/inventory"));
            assertTrue(get(manager, "/inventory").body().contains("Đã cập nhật ngưỡng cảnh báo."));
            var view = stock.readStock(id, "fixture", "fixture", true);
            assertEquals(0, view.threshold());
            assertEquals(3, view.quantity());
            assertEquals(StockStatus.NORMAL, view.status());
            assertTrue(view.updatedAt().isAfter(oldTime));
            assertFalse(get(manager, query + "&view=alert").body().contains(prefix + "-01"));

            var token = csrf(get(owner, query).body());
            assertEquals(302, post(owner, thresholdPath(id), "value=3", token).statusCode());
            assertEquals(StockStatus.LOW, stock.readStock(id, "fixture", "fixture", true).status());
            assertTrue(get(owner, query + "&view=alert").body().contains(prefix + "-01"));
            token = csrf(get(owner, query).body());
            assertEquals(302, post(owner, thresholdPath(zero), "value=0", token).statusCode());
            assertEquals(StockStatus.OUT_OF_STOCK, stock.readStock(zero, "fixture", "fixture", true).status());
            assertTrue(get(owner, query + "&view=alert").body().contains(prefix + "-02"));

            token = csrf(get(owner, query).body());
            assertEquals(302, post(owner, thresholdPath(id), "value=2147483647", token).statusCode());
            assertEquals(Integer.MAX_VALUE, metadata.findById(id).orElseThrow().getThreshold());
            assertEquals(3, stock.readStock(id, "fixture", "fixture", true).quantity());
        }
    }

    @Test
    void rejectsInvalidThresholdAndUnauthorizedWrites() throws Exception {
        var id = create("01", "Giữ nguyên ngưỡng", true, 3);
        var inactive = create("02", "Ngừng", false, 0);
        var before = stock.readStock(id, "fixture", "fixture", true);
        var inactiveBefore = stock.readStock(inactive, "fixture", "fixture", true);
        String query = "/inventory?keyword=" + prefix;
        try (var manager = login(AccountRoles.MANAGER, false);
                var staff = login(AccountRoles.STAFF, false);
                var temporary = login(AccountRoles.MANAGER, true);
                var guest = HttpClient.newHttpClient()) {
            var token = csrf(get(manager, query).body());
            for (var form : List.of("value=-1", "value=1.5", "value=2.0", "value=", "value=abc",
                    "value=2147483648", "value=3&value=4", "value=3&quantity=100", "")) {
                var invalid = post(manager, thresholdPath(id), form, token);
                assertEquals(400, invalid.statusCode(), form);
                assertTrue(invalid.body().contains("Ngưỡng cảnh báo phải là số nguyên"));
                assertTrue(invalid.body().contains("Nhập lại ngưỡng"));
            }
            assertEquals(409, post(manager, thresholdPath(inactive), "value=9", token).statusCode());
            var unknown = ProductIdentifier.of(UUID.randomUUID().toString());
            assertEquals(404, post(manager, thresholdPath(unknown), "value=9", token).statusCode());
            assertEquals(403, post(manager, thresholdPath(id), "value=9", null).statusCode());
            assertEquals(403, post(staff, thresholdPath(id), "value=9", csrf(get(staff, query).body())).statusCode());
            assertEquals(403, post(guest, thresholdPath(id), "value=9", null).statusCode());
            var restricted = post(temporary, thresholdPath(id), "value=9",
                    csrf(get(temporary, "/account/password").body()));
            assertEquals(302, restricted.statusCode());
            assertTrue(restricted.headers().firstValue("Location").orElseThrow()
                    .endsWith("/account/password?restricted"));
            assertEquals(before, stock.readStock(id, "fixture", "fixture", true));
            assertEquals(inactiveBefore, stock.readStock(inactive, "fixture", "fixture", true));
        }
    }

    @Test
    void rollsBackThresholdAndTimestampWhenDatabaseRejectsUpdate() throws Exception {
        var id = create("01", "Rollback ngưỡng", true, 3);
        var before = stock.readStock(id, "fixture", "fixture", true);
        try (var manager = login(AccountRoles.MANAGER, false)) {
            var token = csrf(get(manager, "/inventory?keyword=" + prefix).body());
            // Chỉ chạy trên Database test đã được TestDatabaseGuard kiểm tra.
            jdbc.execute("ALTER TABLE inventory_metadata ADD CONSTRAINT it_inv_threshold_rollback CHECK (threshold <> 123456789)");
            try {
                var failed = post(manager, thresholdPath(id), "value=123456789", token);
                assertEquals(503, failed.statusCode());
                assertTrue(failed.body().contains("Không thể xác nhận cập nhật ngưỡng"));
                assertEquals(before, stock.readStock(id, "fixture", "fixture", true));
            } finally {
                jdbc.execute("ALTER TABLE inventory_metadata DROP CHECK it_inv_threshold_rollback");
            }
        }
    }

    @Test
    void refusesThresholdUpdateWhenStockMetadataIsMissing() throws Exception {
        var id = create("01", "Thiếu metadata", true, 3);
        try (var manager = login(AccountRoles.MANAGER, false)) {
            var token = csrf(get(manager, "/inventory?keyword=" + prefix).body());
            transactions.executeWithoutResult(s -> metadata.deleteById(id));
            assertEquals(503, post(manager, thresholdPath(id), "value=7", token).statusCode());
            assertFalse(metadata.existsById(id));
            assertEquals(3, inventory.findByProductIdentifier(id).orElseThrow().getQuantity().getAmount().intValueExact());
        }
    }

    private static String thresholdPath(ProductIdentifier id) {
        return "/inventory/" + id + "/threshold";
    }

    private HttpResponse<String> post(HttpClient client, String path, String form, String token) throws Exception {
        String body = token == null ? form : form + (form.isEmpty() ? "" : "&") + "_csrf=" + enc(token);
        return client.send(HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private ProductIdentifier create(String suffix, String name, boolean active, int quantity) {
        return transactions.execute(s -> {
            var product = catalog.save(new ToolProduct(prefix + "-" + suffix, name, 1000, "Kìm", "Cái",
                    "Kiểm thử", "fixture.png", null, null, null, Map.of(),
                    active ? ProductStatus.ACTIVE : ProductStatus.INACTIVE));
            productFixtures.add(product.getId());
            stock.initializeStock(product);
            if (quantity > 0) {
                var item = inventory.findByProductIdentifier(product.getId()).orElseThrow();
                inventory.save(item.increaseQuantity(Quantity.of(quantity)));
            }
            return product.getId();
        });
    }

    private HttpClient login(Role role, boolean temporary) throws Exception {
        UserAccount account = transactions.execute(s -> {
            var username = "inv-it-" + UUID.randomUUID();
            var created = users.create(username, UnencryptedPassword.of(PASSWORD), username + "@example.test", role);
            accountFixtures.add(created.getId());
            profiles.save(AccountProfileFixtures.profile(created,
                    "093%07d".formatted(ThreadLocalRandom.current().nextInt(10_000_000)), temporary));
            return created;
        });
        var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        var token = csrf(get(client, "/login").body());
        var form = "username=" + enc(account.getUsername()) + "&password=" + enc(PASSWORD) + "&_csrf=" + enc(token);
        var result = client.send(HttpRequest.newBuilder(uri("/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(302, result.statusCode());
        assertTrue(result.headers().firstValue("Location").orElseThrow().endsWith("/"));
        return client;
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static String csrf(String html) {
        var matcher = CSRF.matcher(html);
        assertTrue(matcher.find(), "Missing CSRF token");
        return matcher.group(1);
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
