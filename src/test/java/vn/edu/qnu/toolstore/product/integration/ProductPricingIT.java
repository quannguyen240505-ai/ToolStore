package vn.edu.qnu.toolstore.product.integration;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.config.StoreTimeConfiguration;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.PriceChange;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.repository.PriceChangeRepository;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class ProductPricingIT {

    private static final String PASSWORD = "fixture-price-password";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");
    private static final AtomicInteger PHONES = new AtomicInteger(500);

    private final List<UserAccountIdentifier> userFixtures = new ArrayList<>();
    private final List<ProductIdentifier> productFixtures = new ArrayList<>();
    private final List<String> imageFixtures = new ArrayList<>();

    @LocalServerPort int port;
    @Value("${salespoint.storage.location}") String storageLocation;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired ToolProductCatalog catalog;
    @Autowired PriceChangeRepository priceChanges;
    @Autowired ProductCatalogService catalogService;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired InventoryMetadataRepository metadata;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanFixtures() {
        for (var pid : productFixtures) {
            transactions.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM price_change WHERE product_id = ?", pid.toString());
                catalog.findById(pid).ifPresent(p -> imageFixtures.add(p.getImagePath()));
                metadata.deleteById(pid);
                inventory.findByProductIdentifier(pid).ifPresent(inventory::delete);
                catalog.findById(pid).ifPresent(catalog::delete);
            });
        }
        productFixtures.clear();
        for (var path : imageFixtures) {
            try {
                if (path != null && !path.isBlank()) {
                    Files.deleteIfExists(Path.of(storageLocation).resolve("products").resolve(path));
                }
            } catch (Exception ignored) {
            }
        }
        imageFixtures.clear();
        for (var uid : userFixtures) {
            transactions.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", uid.toString());
                users.get(uid).ifPresent(users::delete);
            });
        }
        userFixtures.clear();
    }

    @Test
    void schedulesNextDayPriceReplacesSameDayPreservesPendingOnInvalidInputAndEnforcesRbacAndCsrf() throws Exception {
        var owner = register(AccountRoles.OWNER, "Chủ Cửa Hàng", false);
        var manager = register(AccountRoles.MANAGER, "Quản Lý Giá", false);
        var staff = register(AccountRoles.STAFF, "Nhân Viên Bán", false);
        var tempManager = register(AccountRoles.MANAGER, "Quản Lý Tạm", true);

        var pid = persistProduct("SP-PRC-01", "Kìm bấm dây", 100_000L, ProductStatus.ACTIVE);
        var inactivePid = persistProduct("SP-PRC-02", "Kìm ngừng bán", 80_000L, ProductStatus.INACTIVE);

        var ownerClient = login(owner.getUsername());
        var managerClient = login(manager.getUsername());
        var staffClient = login(staff.getUsername());
        var tempClient = login(tempManager.getUsername());

        // 1. STAFF cannot access GET/POST /products/{id}/price and does not see pending price or update button
        var staffDetail = get(staffClient, "/products/" + pid);
        assertEquals(200, staffDetail.statusCode());
        assertTrue(staffDetail.body().contains("100.000 ₫"));
        assertFalse(staffDetail.body().contains("Cập nhật giá"));
        assertFalse(staffDetail.body().contains("Giá chờ áp dụng"));
        assertEquals(403, get(staffClient, "/products/" + pid + "/price").statusCode());
        var staffCsrf = csrfToken(get(staffClient, "/account/password").body());
        assertEquals(403, postForm(staffClient, "/products/" + pid + "/price",
                Map.of("price", "120000"), staffCsrf).statusCode());

        // 2. Temp-password MANAGER is restricted to /account/password?restricted
        var tempResp = get(tempClient, "/products/" + pid + "/price");
        assertEquals(302, tempResp.statusCode());
        assertTrue(tempResp.headers().firstValue("location").orElse("").endsWith("/account/password?restricted"));

        // 3. Missing CSRF is rejected with 403
        assertEquals(403, postForm(ownerClient, "/products/" + pid + "/price",
                Map.of("price", "120000"), null).statusCode());

        // 4. Missing product returns 404
        assertEquals(404, get(ownerClient, "/products/non-existent-id/price").statusCode());
        var ownerPricePage = get(ownerClient, "/products/" + pid + "/price");
        assertEquals(200, ownerPricePage.statusCode());
        assertTrue(ownerPricePage.body().contains("Cập nhật giá bán"));
        assertTrue(ownerPricePage.body().contains("Chưa có"));
        var ownerCsrf = csrfToken(ownerPricePage.body());
        assertEquals(404, postForm(ownerClient, "/products/non-existent-id/price",
                Map.of("price", "120000"), ownerCsrf).statusCode());

        // 5. Reject injected out-of-scope parameters (e.g., effectiveAt / updatedBy) with 400
        assertEquals(400, postForm(ownerClient, "/products/" + pid + "/price",
                Map.of("price", "120000", "effectiveAt", "2026-01-01T00:00:00Z"), ownerCsrf).statusCode());
        assertEquals(0L, priceChanges.lastRevision(pid));

        // 6. OWNER schedules first valid price -> current stays 100.000, pending becomes 120.000 (rev 1)
        var firstSchedule = postForm(ownerClient, "/products/" + pid + "/price",
                Map.of("price", "120000"), ownerCsrf);
        assertEquals(302, firstSchedule.statusCode());
        assertTrue(firstSchedule.headers().firstValue("location").orElse("").endsWith("/products/" + pid + "?done=priced"));

        var detailAfterFirst = get(ownerClient, "/products/" + pid + "?done=priced");
        assertEquals(200, detailAfterFirst.statusCode());
        assertTrue(detailAfterFirst.body().contains("Đã ghi nhận giá chờ, chưa thay đổi giá hiện hành."));
        assertTrue(detailAfterFirst.body().contains("100.000 ₫"));
        assertTrue(detailAfterFirst.body().contains("120.000 ₫"));
        assertTrue(detailAfterFirst.body().contains("Chủ Cửa Hàng"));
        assertTrue(detailAfterFirst.body().contains("00:00 ngày"));

        // 7. MANAGER updates price again on the same day -> revision 2 replaces pending as 135.000
        var managerDialog = get(managerClient, "/products/" + pid + "/price");
        assertEquals(200, managerDialog.statusCode());
        assertTrue(managerDialog.body().contains("120.000 ₫"));
        var managerCsrf = csrfToken(managerDialog.body());

        var secondSchedule = postForm(managerClient, "/products/" + pid + "/price",
                Map.of("price", "135000"), managerCsrf);
        assertEquals(302, secondSchedule.statusCode());
        assertEquals(2L, priceChanges.lastRevision(pid));

        var detailAfterSecond = get(managerClient, "/products/" + pid);
        assertEquals(200, detailAfterSecond.statusCode());
        assertTrue(detailAfterSecond.body().contains("100.000 ₫"));
        assertTrue(detailAfterSecond.body().contains("135.000 ₫"));
        assertTrue(detailAfterSecond.body().contains("Quản Lý Giá"));
        // Initial Product.getPrice() is never mutated
        assertEquals(100_000L, catalog.findById(pid).orElseThrow().initialPriceVnd());

        // 8. Invalid prices (blank, 0, negative, decimal, overflow) return 400 and keep rev 2 pending intact
        for (String invalid : List.of("", "0", "-5000", "135000.5", "999999999999999999999999", "abc")) {
            var bad = postForm(managerClient, "/products/" + pid + "/price",
                    Map.of("price", invalid), managerCsrf);
            assertEquals(400, bad.statusCode(), "Expected 400 for invalid price: " + invalid);
            assertTrue(bad.body().contains("Không ghi nhận giá không hợp lệ."));
            assertTrue(bad.body().contains("135.000 ₫"));
            assertEquals(2L, priceChanges.lastRevision(pid));
        }

        // 9. Verify effectiveAt is 00:00 next day in Asia/Ho_Chi_Minh and ProductCatalogService resolves across midnight
        var latestPending = priceChanges.latestPending(pid, Instant.now()).orElseThrow();
        assertEquals(2L, latestPending.getRevision());
        assertEquals(135_000L, latestPending.getPriceVnd());
        assertEquals(manager.getId(), latestPending.getUpdatedBy());
        assertEquals("Quản Lý Giá", latestPending.getUpdatedByName());
        var expectedEffective = latestPending.getUpdatedAt()
                .atZone(StoreTimeConfiguration.STORE_ZONE)
                .toLocalDate().plusDays(1)
                .atStartOfDay(StoreTimeConfiguration.STORE_ZONE)
                .toInstant();
        assertEquals(expectedEffective, latestPending.getEffectiveAt());

        // 1ms before 00:00 -> still initial price 100.000
        assertEquals(100_000L, catalogService.getSaleProduct(pid, expectedEffective.minusMillis(1)).unitPriceVnd());
        // Exact 00:00 -> revision 2 (135.000) takes effect automatically without scheduler
        assertEquals(135_000L, catalogService.getSaleProduct(pid, expectedEffective).unitPriceVnd());

        // 10. OWNER/MANAGER can also schedule price on INACTIVE product; snapshot still reports INACTIVE status
        var inactivePost = postForm(ownerClient, "/products/" + inactivePid + "/price",
                Map.of("price", "95000"), ownerCsrf);
        assertEquals(302, inactivePost.statusCode());
        var inactivePending = priceChanges.latestPending(inactivePid, Instant.now()).orElseThrow();
        var inactiveSnap = catalogService.getSaleProduct(inactivePid, inactivePending.getEffectiveAt());
        assertEquals(ProductStatus.INACTIVE, inactiveSnap.status());
        assertEquals(95_000L, inactiveSnap.unitPriceVnd());
    }

    @Test
    void preservesConfirmedAtPriceAcrossMidnightForSaleCheckoutAndResolvesMultiDayHistory() {
        var manager = register(AccountRoles.MANAGER, "Quản Lý Lịch Giá", false);
        var pid = persistProduct("SP-PRC-MID", "Cờ lê đa năng", 150_000L, ProductStatus.ACTIVE);

        var day1Update1 = Instant.parse("2026-12-29T04:00:00Z"); // 11:00+07
        var day1Update2 = Instant.parse("2026-12-29T09:00:00Z"); // 16:00+07
        var day2Midnight = Instant.parse("2026-12-29T17:00:00Z"); // 2026-12-30 00:00+07
        var day2Update = Instant.parse("2026-12-30T03:00:00Z"); // 2026-12-30 10:00+07
        var day3Midnight = Instant.parse("2026-12-30T17:00:00Z"); // 2026-12-31 00:00+07

        transactions.executeWithoutResult(status -> {
            priceChanges.save(new PriceChange(pid, 1L, 160_000L, manager.getId(), "Quản Lý Lịch Giá",
                    day1Update1, day2Midnight));
            priceChanges.save(new PriceChange(pid, 2L, 175_000L, manager.getId(), "Quản Lý Lịch Giá",
                    day1Update2, day2Midnight));
            priceChanges.save(new PriceChange(pid, 3L, 190_000L, manager.getId(), "Quản Lý Lịch Giá",
                    day2Update, day3Midnight));
        });

        // Simulate SALE T1 confirmed 10s before midnight, and T2 executing under lockProducts AFTER midnight
        Instant confirmedAtBeforeMidnight = day2Midnight.minusSeconds(10);
        var t2Snapshot = transactions.execute(status -> {
            catalogService.lockProducts(List.of(pid));
            return catalogService.getSaleProduct(pid, confirmedAtBeforeMidnight);
        });
        assertNotNull(t2Snapshot);
        assertEquals(150_000L, t2Snapshot.unitPriceVnd());
        assertEquals(confirmedAtBeforeMidnight, t2Snapshot.asOf());

        // New CART / checkout at 00:00 day 2 sees revision 2 (175.000)
        assertEquals(175_000L, catalogService.getSaleProduct(pid, day2Midnight).unitPriceVnd());
        // Day 2 afternoon still sees revision 2 (175.000), not day 3's 190.000
        assertEquals(175_000L, catalogService.getSaleProduct(pid, day3Midnight.minusMillis(1)).unitPriceVnd());
        // Day 3 00:00 sees revision 3 (190.000)
        assertEquals(190_000L, catalogService.getSaleProduct(pid, day3Midnight).unitPriceVnd());
        // T2 confirmed on day 2 crossing into day 3 still preserves day 2 price (175.000)
        assertEquals(175_000L, catalogService.getSaleProduct(pid, day2Midnight.plusSeconds(120)).unitPriceVnd());
        // Product.getPrice() remains untouched at initial 150.000
        assertEquals(150_000L, catalog.findById(pid).orElseThrow().initialPriceVnd());
    }

    @Test
    void serializesConcurrentUpdatesRollsBackOnDatabaseFailureAndRejectsRevokedManager() throws Exception {
        var owner = register(AccountRoles.OWNER, "Chủ Đồng Thời", false);
        var manager = register(AccountRoles.MANAGER, "Quản Lý Đồng Thời", false);
        var pid = persistProduct("SP-PRC-CONC", "Máy mài góc", 500_000L, ProductStatus.ACTIVE);

        var ownerClient = login(owner.getUsername());
        var managerClient = login(manager.getUsername());
        var ownerCsrf = csrfToken(get(ownerClient, "/products/" + pid + "/price").body());
        var managerCsrf = csrfToken(get(managerClient, "/products/" + pid + "/price").body());

        // 1. Concurrent updates from OWNER and MANAGER serialize cleanly under ToolProduct PESSIMISTIC_WRITE lock
        var startGate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var f1 = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return postForm(ownerClient, "/products/" + pid + "/price",
                        Map.of("price", "520000"), ownerCsrf).statusCode();
            });
            var f2 = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return postForm(managerClient, "/products/" + pid + "/price",
                        Map.of("price", "530000"), managerCsrf).statusCode();
            });
            startGate.countDown();
            assertEquals(302, f1.get(15, TimeUnit.SECONDS));
            assertEquals(302, f2.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(2L, priceChanges.lastRevision(pid));
        long committedPendingPrice = priceChanges.latestPending(pid, Instant.now()).orElseThrow().getPriceVnd();
        assertTrue(committedPendingPrice == 520_000L || committedPendingPrice == 530_000L);

        // 2. Database write failure rolls back cleanly, returns 503, and preserves existing valid pending price
        jdbc.execute("ALTER TABLE price_change ADD CONSTRAINT it_price_rollback CHECK (price_vnd <> 777777)");
        try {
            var failed = postForm(ownerClient, "/products/" + pid + "/price",
                    Map.of("price", "777777"), ownerCsrf);
            assertEquals(503, failed.statusCode());
        } finally {
            jdbc.execute("ALTER TABLE price_change DROP CHECK it_price_rollback");
        }
        assertEquals(2L, priceChanges.lastRevision(pid));
        assertEquals(committedPendingPrice, priceChanges.latestPending(pid, Instant.now()).orElseThrow().getPriceVnd());

        // 3. Revoking manager's account blocks POST /products/{id}/price and leaves price_change untouched
        transactions.executeWithoutResult(status -> {
            users.disable(manager.getId());
            var profile = profiles.findById(manager.getId()).orElseThrow();
            profile.revokeSessions();
            profiles.save(profile);
        });
        var revoked = postForm(managerClient, "/products/" + pid + "/price",
                Map.of("price", "600000"), managerCsrf);
        assertTrue(revoked.statusCode() == 302 || revoked.statusCode() == 403);
        assertEquals(2L, priceChanges.lastRevision(pid));
    }

    private ProductIdentifier persistProduct(String sku, String name, long initialPriceVnd, ProductStatus status) {
        return transactions.execute(tx -> {
            String fileName = "it-price-" + UUID.randomUUID() + ".png";
            try {
                Path dir = Path.of(storageLocation).resolve("products");
                Files.createDirectories(dir);
                Files.write(dir.resolve(fileName), PNG_BYTES);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
            imageFixtures.add(fileName);
            var product = catalog.save(new ToolProduct(sku, name, initialPriceVnd, "Kìm", "Cái",
                    "Cắt và bấm dây", fileName, "Bosch", "Mô tả test giá", "8 inch",
                    Map.of("Chất liệu", "Cr-V"), status));
            inventory.save(new UniqueInventoryItem(product, Quantity.of(10)));
            metadata.save(new InventoryMetadata(product.getId(), LocalDateTime.now(StoreTimeConfiguration.STORE_ZONE)));
            productFixtures.add(product.getId());
            return product.getId();
        });
    }

    private UserAccount register(Role role, String fullName, boolean mustChangePassword) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = "prc_" + role.getName().toLowerCase() + "_" + suffix;
        String phone = String.format("097%07d", PHONES.incrementAndGet());
        return transactions.execute(tx -> {
            var account = users.create(username, UnencryptedPassword.of(PASSWORD), username + "@toolstore.local", role);
            var profile = AccountProfile.forNewAccount(account, fullName, phone, Instant.now());
            if (!mustChangePassword) {
                profile.completePasswordChange();
            }
            profiles.save(profile);
            userFixtures.add(account.getId());
            return account;
        });
    }

    private HttpClient login(String username) throws Exception {
        var client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var loginPage = get(client, "/login");
        assertEquals(200, loginPage.statusCode());
        var csrf = csrfToken(loginPage.body());
        var resp = postForm(client, "/login", Map.of("username", username, "password", PASSWORD), csrf);
        assertEquals(302, resp.statusCode());
        assertTrue(resp.headers().firstValue("location").orElse("").endsWith("/"));
        return client;
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> postForm(HttpClient client, String path, Map<String, String> fields, String csrf)
            throws Exception {
        var all = new LinkedHashMap<>(fields);
        if (csrf != null) {
            all.put("_csrf", csrf);
        }
        var body = new StringBuilder();
        for (var entry : all.entrySet()) {
            if (!body.isEmpty()) {
                body.append('&');
            }
            body.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String csrfToken(String html) {
        var matcher = CSRF.matcher(html);
        assertTrue(matcher.find(), "CSRF token missing from HTML");
        return matcher.group(1);
    }
}
