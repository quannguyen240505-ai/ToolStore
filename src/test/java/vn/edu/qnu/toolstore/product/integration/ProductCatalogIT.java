package vn.edu.qnu.toolstore.product.integration;

import java.io.ByteArrayOutputStream;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class ProductCatalogIT {

    private static final String PASSWORD = "fixture-prd-password";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");
    private static final byte[] TRUNCATED_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13
    };
    private static final AtomicInteger PHONES = new AtomicInteger();

    private final List<UserAccountIdentifier> userFixtures = new ArrayList<>();
    private final List<ProductIdentifier> productFixtures = new ArrayList<>();
    private final List<String> imageFixtures = new ArrayList<>();

    @LocalServerPort int port;
    @Value("${salespoint.storage.location}") String storageLocation;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired ToolProductCatalog catalog;
    @Autowired ProductCatalogService catalogService;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired InventoryMetadataRepository metadata;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanFixtures() {
        for (var pid : productFixtures) {
            transactions.executeWithoutResult(status -> {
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
    void enforcesCatalogServiceContractSnapshotAndOrderedPessimisticLocking() throws Exception {
        var manager = register(AccountRoles.MANAGER, false);
        try (var browser = login(manager)) {
            var id1 = createViaHttp(browser, "prd-it-a1", "Búa thép 500g", "Búa", "Cái", "Đóng đinh", "85000", "ACTIVE");
            var id2 = createViaHttp(browser, "prd-it-a2", "Kìm điện 8 inch", "Kìm", "Cái", "Cắt dây", "120000", "INACTIVE");

            Instant asOf = Instant.parse("2027-01-01T08:00:00Z");
            assertEquals("PRD-IT-A1", catalogService.getSaleProduct(id1, asOf).sku());
            assertEquals(85_000L, catalogService.getSaleProduct(id1, asOf).unitPriceVnd());
            assertEquals(ProductStatus.ACTIVE, catalogService.getSaleProduct(id1, asOf).status());
            assertEquals(asOf, catalogService.getSaleProduct(id1, asOf).asOf());
            assertTrue(catalogService.isActive(id1));
            assertFalse(catalogService.isActive(id2));
            assertEquals(id1, catalogService.getProduct(id1).getId());
            assertThrows(ProductNotFoundException.class, () -> catalogService.getProduct(ProductIdentifier.of("missing-id")));

            // lockProducts requires an active transaction and rejects empty/duplicate/missing IDs.
            assertThrows(IllegalTransactionStateException.class, () -> catalogService.lockProducts(List.of(id1)));
            assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(
                    s -> catalogService.lockProducts(List.of())));
            assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(
                    s -> catalogService.lockProducts(List.of(id1, id1))));
            assertThrows(ProductNotFoundException.class, () -> transactions.executeWithoutResult(
                    s -> catalogService.lockProducts(List.of(id1, ProductIdentifier.of("missing-id")))));

            // Concurrent lock contention verifies real MySQL row locking and committed state visibility.
            try (var pool = Executors.newFixedThreadPool(2)) {
                var locked = new CountDownLatch(1);
                var release = new CountDownLatch(1);
                var secondStarted = new CountDownLatch(1);
                var first = pool.submit(() -> transactions.executeWithoutResult(status -> {
                    catalogService.lockProducts(List.of(id2, id1));
                    var p = catalog.findById(id1).orElseThrow();
                    p.changeStatus(ProductStatus.INACTIVE);
                    catalog.save(p);
                    locked.countDown();
                    await(release);
                }));
                try {
                    assertTrue(locked.await(8, TimeUnit.SECONDS));
                    var second = pool.submit(() -> transactions.execute(status -> {
                        secondStarted.countDown();
                        catalogService.lockProducts(List.of(id1));
                        return catalogService.isActive(id1);
                    }));
                    assertTrue(secondStarted.await(8, TimeUnit.SECONDS));
                    assertThrows(TimeoutException.class, () -> second.get(300, TimeUnit.MILLISECONDS));
                    release.countDown();
                    first.get(10, TimeUnit.SECONDS);
                    assertFalse(second.get(10, TimeUnit.SECONDS));
                } finally {
                    release.countDown();
                }
            }
        }
    }

    @Test
    void supportsFullLifecycleSearchStatusPreservingStockAndRoleIsolation() throws Exception {
        var owner = register(AccountRoles.OWNER, false);
        var manager = register(AccountRoles.MANAGER, false);
        var staff = register(AccountRoles.STAFF, false);
        var tempStaff = register(AccountRoles.STAFF, true);

        try (var managerBrowser = login(manager); var staffBrowser = login(staff);
                var ownerBrowser = login(owner); var tempBrowser = login(tempStaff); var guest = new Browser()) {

            // Sidebar shows /products link for OWNER, MANAGER and STAFF.
            assertTrue(ownerBrowser.get("/").body().contains("href=\"/products\""));
            assertTrue(managerBrowser.get("/").body().contains("href=\"/products\""));
            assertTrue(staffBrowser.get("/").body().contains("href=\"/products\""));
            assertEquals(403, guest.get("/products").statusCode());
            assertRedirect("/account/password?restricted", tempBrowser.get("/products"));

            // Create active product: stock=0, threshold=5 initialized atomically.
            var activeId = createViaHttp(managerBrowser, "sp-it-01", "Kìm điện 8 inch", "Kìm", "Cái",
                    "Kẹp và cắt dây điện", "120000", "ACTIVE");
            var activeDetail = managerBrowser.get("/products/" + activeId);
            assertEquals(200, activeDetail.statusCode());
            assertTrue(activeDetail.body().contains("SP-IT-01"));
            assertTrue(activeDetail.body().contains("120.000 ₫"));
            assertTrue(activeDetail.body().contains("0 Cái"));
            assertTrue(activeDetail.body().contains("Hết hàng"));
            assertTrue(activeDetail.body().contains("Ngưỡng cảnh báo"));
            assertEquals(0, inventory.findByProductIdentifier(activeId).orElseThrow()
                    .getQuantity().getAmount().intValueExact());
            assertEquals(InventoryMetadata.DEFAULT_THRESHOLD, metadata.findById(activeId).orElseThrow().getThreshold());
            var imageResponse = managerBrowser.getBytes("/products/" + activeId + "/image");
            assertEquals(200, imageResponse.statusCode());
            assertTrue(imageResponse.headers().firstValue("Cache-Control").orElse("").contains("no-store"));

            // Increase stock to 7 and change threshold to 3 (simulating INV activity) to verify PRD preserves them.
            transactions.executeWithoutResult(status -> {
                var item = inventory.findByProductIdentifier(activeId).orElseThrow();
                item.increaseQuantity(Quantity.of(7));
                inventory.save(item);
                var info = metadata.findById(activeId).orElseThrow();
                info.changeThreshold(3);
                metadata.save(info);
            });

            // Create a second active out-of-stock product and an inactive product.
            var outOfStockId = createViaHttp(ownerBrowser, "sp-it-02", "Tua vít 2 đầu", "Tua vít", "Cái",
                    "Vặn vít hai đầu", "45000", "ACTIVE");
            var inactiveId = createViaHttp(managerBrowser, "sp-it-03", "Bộ khóa lục giác", "Lục giác", "Bộ",
                    "Tháo vít lục giác", "99000", "INACTIVE");

            // STAFF sees active products (including out-of-stock), never sees inactive or threshold or admin actions.
            var staffList = staffBrowser.get("/products");
            assertEquals(200, staffList.statusCode());
            assertTrue(staffList.body().contains("SP-IT-01"));
            assertTrue(staffList.body().contains("SP-IT-02"));
            assertFalse(staffList.body().contains("SP-IT-03"));
            assertFalse(staffList.body().contains("Thêm sản phẩm"));
            var staffSearchInactive = staffBrowser.get("/products?keyword=SP-IT-03");
            assertEquals(200, staffSearchInactive.statusCode());
            assertTrue(staffSearchInactive.body().contains("Không tìm thấy sản phẩm phù hợp"));
            assertFalse(staffSearchInactive.body().contains("Bộ khóa lục giác"));

            var staffOutDetail = staffBrowser.get("/products/" + outOfStockId);
            assertEquals(200, staffOutDetail.statusCode());
            assertTrue(staffOutDetail.body().contains("Hết hàng"));
            assertFalse(staffOutDetail.body().contains("Ngưỡng cảnh báo"));
            assertFalse(staffOutDetail.body().contains("Chỉnh sửa thông tin"));
            assertEquals(404, staffBrowser.get("/products/" + inactiveId).statusCode());
            assertEquals(404, staffBrowser.getBytes("/products/" + inactiveId + "/image").statusCode());
            assertEquals(403, staffBrowser.get("/products/new").statusCode());
            assertEquals(403, staffBrowser.get("/products/" + activeId + "/edit").statusCode());
            assertEquals(403, staffBrowser.postForm("/products/" + activeId + "/deactivate", Map.of(),
                    staffBrowser.get("/account/password")).statusCode());

            // Advanced search combines criteria with AND.
            var adv = managerBrowser.get("/products?toolType=" + enc("Kìm") + "&usage=" + enc("dây điện")
                    + "&dimension=" + enc("8 inch") + "&spec=" + enc("Cr-V"));
            assertEquals(200, adv.statusCode());
            assertTrue(adv.body().contains("SP-IT-01"));
            assertFalse(adv.body().contains("SP-IT-02"));
            assertFalse(managerBrowser.get("/products?toolType=" + enc("Kìm") + "&dimension=" + enc("12 inch"))
                    .body().contains("SP-IT-01"));

            // Edit product preserves SKU, price, status, stock and threshold; rejects injected sku field.
            var editForm = managerBrowser.get("/products/" + activeId + "/edit");
            assertEquals(400, managerBrowser.postMultipart("/products/" + activeId + "/edit",
                    Map.of("sku", "NEW-SKU", "name", "Kìm đổi", "toolType", "Kìm", "unit", "Cái",
                            "usage", "Cắt dây"), null, editForm).statusCode());
            var updated = managerBrowser.postMultipart("/products/" + activeId + "/edit",
                    Map.of("name", "Kìm điện cách điện", "toolType", "Kìm", "unit", "Cái", "usage", "Cắt dây",
                            "brand", "Stanley", "dimension", "8 inch", "description", "Mô tả mới",
                            "specifications", "Cách điện: 1000V"), null, editForm);
            assertRedirect("/products/" + activeId + "?done=updated", updated);
            var reloaded = catalog.findById(activeId).orElseThrow();
            assertEquals("SP-IT-01", reloaded.getSku());
            assertEquals("Kìm điện cách điện", reloaded.getName());
            assertEquals(120_000L, reloaded.initialPriceVnd());
            assertEquals(7, inventory.findByProductIdentifier(activeId).orElseThrow()
                    .getQuantity().getAmount().intValueExact());
            assertEquals(3, metadata.findById(activeId).orElseThrow().getThreshold());

            // Deactivate and reactivate preserve stock and threshold; redundant transitions return 409.
            var deactivatePage = managerBrowser.get("/products/" + activeId + "/deactivate");
            assertRedirect("/products/" + activeId + "?done=deactivated",
                    managerBrowser.postForm("/products/" + activeId + "/deactivate", Map.of(), deactivatePage));
            assertFalse(catalogService.isActive(activeId));
            assertEquals(409, managerBrowser.postForm("/products/" + activeId + "/deactivate", Map.of(),
                    deactivatePage).statusCode());
            assertEquals(404, staffBrowser.get("/products/" + activeId).statusCode());
            assertEquals(7, inventory.findByProductIdentifier(activeId).orElseThrow()
                    .getQuantity().getAmount().intValueExact());
            assertEquals(3, metadata.findById(activeId).orElseThrow().getThreshold());

            var activatePage = managerBrowser.get("/products/" + activeId + "/activate");
            assertRedirect("/products/" + activeId + "?done=activated",
                    managerBrowser.postForm("/products/" + activeId + "/activate", Map.of(), activatePage));
            assertTrue(catalogService.isActive(activeId));
            assertEquals(409, managerBrowser.postForm("/products/" + activeId + "/activate", Map.of(),
                    activatePage).statusCode());
            assertEquals(200, staffBrowser.get("/products/" + activeId).statusCode());

            // Duplicate SKU (case-insensitive against inactive product) and invalid price/image are rejected.
            var newForm = managerBrowser.get("/products/new");
            var dupResp = managerBrowser.postMultipart("/products",
                    productFormFields("sp-it-03", "Trùng SKU", "Kìm", "Cái", "Cắt", "50000", "ACTIVE"),
                    PNG_BYTES, newForm);
            assertEquals(400, dupResp.statusCode());
            assertTrue(dupResp.body().contains("SKU đã tồn tại."));

            var badPrice = managerBrowser.postMultipart("/products",
                    productFormFields("sp-it-99", "Giá sai", "Kìm", "Cái", "Cắt", "-100", "ACTIVE"),
                    PNG_BYTES, newForm);
            assertEquals(400, badPrice.statusCode());
            assertTrue(badPrice.body().contains("Giá ban đầu phải là số nguyên dương VND."));
            assertTrue(catalog.findBySkuIgnoreCase("SP-IT-99").isEmpty());

            var truncatedImg = managerBrowser.postMultipart("/products",
                    productFormFields("sp-it-cut", "Ảnh cắt", "Kìm", "Cái", "Cắt", "50000", "ACTIVE"),
                    TRUNCATED_PNG, newForm);
            assertEquals(400, truncatedImg.statusCode());
            assertTrue(catalog.findBySkuIgnoreCase("SP-IT-CUT").isEmpty());
        }
    }

    @Test
    void rollsBackProductAndCleansUpOrphanImageWhenStockInitializationFails() throws Exception {
        var manager = register(AccountRoles.MANAGER, false);
        Path productsDir = Path.of(storageLocation).resolve("products");
        Files.createDirectories(productsDir);
        long filesBefore = countFiles(productsDir);

        try (var browser = login(manager)) {
            var newForm = browser.get("/products/new");
            jdbc.execute("ALTER TABLE inventory_metadata ADD CONSTRAINT it_prd_rollback CHECK (threshold <> 5)");
            try {
                var failed = browser.postMultipart("/products",
                        productFormFields("sp-it-rb", "Sản phẩm rollback", "Búa", "Cái", "Đóng", "50000", "ACTIVE"),
                        PNG_BYTES, newForm);
                assertEquals(503, failed.statusCode());
                assertTrue(catalog.findBySkuIgnoreCase("SP-IT-RB").isEmpty());
                assertEquals(filesBefore, countFiles(productsDir), "Orphan image must be deleted on rollback");
            } finally {
                jdbc.execute("ALTER TABLE inventory_metadata DROP CHECK it_prd_rollback");
            }
        }
    }

    @Test
    void rendersExactlyOneStockBadgePerProductForNormalLowAndOutOfStockOnListAndDetail() throws Exception {
        var manager = register(AccountRoles.MANAGER, false);
        try (var browser = login(manager)) {
            var normalId = createViaHttp(browser, "SP-BDG-NRM", "Búa tồn bình thường", "Búa", "Cái",
                    "Đóng đinh", "110000", "ACTIVE");
            var lowId = createViaHttp(browser, "SP-BDG-LOW", "Kìm tồn thấp", "Kìm", "Cái",
                    "Cắt dây", "120000", "ACTIVE");
            var outId = createViaHttp(browser, "SP-BDG-OUT", "Tua vít hết hàng", "Tua vít", "Cái",
                    "Vặn vít", "90000", "ACTIVE");

            // Ngưỡng mặc định là 5: NORMAL = 10 (> 5), LOW = 3 (0 < 3 <= 5), OUT_OF_STOCK = 0
            transactions.executeWithoutResult(status -> {
                var normalItem = inventory.findByProductIdentifier(normalId).orElseThrow();
                inventory.save(normalItem.increaseQuantity(Quantity.of(10)));
                var lowItem = inventory.findByProductIdentifier(lowId).orElseThrow();
                inventory.save(lowItem.increaseQuantity(Quantity.of(3)));
            });

            // Kiểm tra màn hình danh sách (List): mỗi dòng chỉ hiển thị đúng một Stock Badge
            assertOnlyStockBadge(browser.get("/products?keyword=SP-BDG-NRM").body(), "Bình thường", "Tồn thấp", "Hết hàng");
            assertOnlyStockBadge(browser.get("/products?keyword=SP-BDG-LOW").body(), "Tồn thấp", "Bình thường", "Hết hàng");
            assertOnlyStockBadge(browser.get("/products?keyword=SP-BDG-OUT").body(), "Hết hàng", "Bình thường", "Tồn thấp");

            // Kiểm tra màn hình chi tiết (Detail): mỗi sản phẩm chỉ hiển thị đúng một Stock Badge
            assertOnlyStockBadge(browser.get("/products/" + normalId).body(), "Bình thường", "Tồn thấp", "Hết hàng");
            assertOnlyStockBadge(browser.get("/products/" + lowId).body(), "Tồn thấp", "Bình thường", "Hết hàng");
            assertOnlyStockBadge(browser.get("/products/" + outId).body(), "Hết hàng", "Bình thường", "Tồn thấp");
        }
    }

    private static void assertOnlyStockBadge(String html, String expected, String forbidden1, String forbidden2) {
        assertTrue(html.contains(expected), "Thiếu Stock Badge mong đợi: " + expected);
        assertFalse(html.contains(forbidden1), "Không được hiển thị đồng thời Stock Badge: " + forbidden1);
        assertFalse(html.contains(forbidden2), "Không được hiển thị đồng thời Stock Badge: " + forbidden2);
    }

    private ProductIdentifier createViaHttp(Browser browser, String sku, String name, String toolType, String unit,
            String usage, String price, String status) throws Exception {
        var form = browser.get("/products/new");
        var response = browser.postMultipart("/products",
                productFormFields(sku, name, toolType, unit, usage, price, status), PNG_BYTES, form);
        assertEquals(302, response.statusCode());
        var location = response.headers().firstValue("Location").orElseThrow();
        var product = catalog.findBySkuIgnoreCase(sku).orElseThrow();
        productFixtures.add(product.getId());
        assertTrue(location.endsWith("/products/" + product.getId() + "?done=created"));
        return product.getId();
    }

    private static Map<String, String> productFormFields(String sku, String name, String toolType, String unit,
            String usage, String price, String status) {
        var fields = new LinkedHashMap<String, String>();
        fields.put("sku", sku);
        fields.put("name", name);
        fields.put("toolType", toolType);
        fields.put("unit", unit);
        fields.put("usage", usage);
        fields.put("dimension", "8 inch");
        fields.put("specifications", "Vật liệu: Thép Cr-V");
        fields.put("initialPrice", price);
        fields.put("status", status);
        return fields;
    }

    private UserAccount register(Role role, boolean temporary) {
        var username = "prd-it-" + UUID.randomUUID();
        return transactions.execute(status -> {
            var account = users.create(username, UnencryptedPassword.of(PASSWORD), username + "@example.test", role);
            userFixtures.add(account.getId());
            profiles.save(AccountProfileFixtures.profile(account, "092%07d".formatted(PHONES.incrementAndGet()), temporary));
            return account;
        });
    }

    private Browser login(UserAccount account) throws Exception {
        var browser = new Browser();
        assertRedirect("/", browser.login(account.getUsername(), PASSWORD));
        return browser;
    }

    private static long countFiles(Path dir) throws Exception {
        try (var stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile).count();
        }
    }

    private static String enc(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static void assertRedirect(String path, HttpResponse<String> response) {
        assertEquals(302, response.statusCode());
        var uri = URI.create(response.headers().firstValue("Location").orElseThrow());
        assertEquals(path, uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for lock test");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }

    private class Browser implements AutoCloseable {
        private final CookieManager cookies = new CookieManager();
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

        HttpResponse<String> get(String path) throws Exception {
            return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<byte[]> getBytes(String path) throws Exception {
            return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        }

        HttpResponse<String> login(String username, String password) throws Exception {
            return postForm("/login", Map.of("username", username, "password", password), get("/login"));
        }

        HttpResponse<String> postForm(String path, Map<String, String> fields, HttpResponse<String> page) throws Exception {
            assertEquals(200, page.statusCode());
            var token = extractCsrf(page.body());
            var form = new LinkedHashMap<>(fields);
            form.put("_csrf", token);
            var body = form.entrySet().stream()
                    .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
                    .collect(java.util.stream.Collectors.joining("&"));
            return client.send(HttpRequest.newBuilder(uri(path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> postMultipart(String path, Map<String, String> fields, byte[] imageBytes,
                HttpResponse<String> page) throws Exception {
            assertEquals(200, page.statusCode());
            String boundary = "----ToolStoreBoundary" + UUID.randomUUID().toString().replace("-", "");
            var out = new ByteArrayOutputStream();
            var all = new LinkedHashMap<>(fields);
            all.put("_csrf", extractCsrf(page.body()));
            for (var entry : all.entrySet()) {
                out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(("Content-Disposition: form-data; name=\"" + entry.getKey() + "\"\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                out.write((entry.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
            if (imageBytes != null) {
                out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                out.write("Content-Disposition: form-data; name=\"image\"; filename=\"tool.png\"\r\n"
                        .getBytes(StandardCharsets.UTF_8));
                out.write("Content-Type: image/png\r\n\r\n".getBytes(StandardCharsets.UTF_8));
                out.write(imageBytes);
                out.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return client.send(HttpRequest.newBuilder(uri(path))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        private String extractCsrf(String html) {
            var matcher = CSRF.matcher(html);
            assertTrue(matcher.find(), "Missing CSRF token in page");
            return matcher.group(1);
        }

        @Override
        public void close() {
            client.close();
        }
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
