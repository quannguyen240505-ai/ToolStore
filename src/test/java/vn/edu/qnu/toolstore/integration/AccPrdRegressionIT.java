package vn.edu.qnu.toolstore.integration;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.config.StoreTimeConfiguration;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.repository.PriceChangeRepository;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm thử hồi quy tổng hợp và liên phân hệ ACC/PRD/INV trên MySQL 8.0.45 thật (Issue #18).
 * Xác minh vòng đời sản phẩm–tồn kho–ngưỡng–cảnh báo, thu hồi phiên/đổi vai trò xuyên module
 * và các trường hợp ngoại lệ về tìm kiếm nâng cao, cập nhật thông tin kèm giá chờ và kiểm tra ảnh.
 * Dùng {@link Clock} cố định theo múi giờ cửa hàng để tránh lệ thuộc mốc 00:00 khi kiểm thử giá chờ.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import({TestDatabaseGuard.class, AccPrdRegressionIT.FixedClockConfig.class})
class AccPrdRegressionIT {

    // Mốc chuẩn 29/12/2026 14:00:00+07:00, cố định để kiểm thử giá chờ không bị ảnh hưởng qua 00:00.
    private static final Instant FIXED_TIME = Instant.parse("2026-12-29T07:00:00Z");
    private static final String PASSWORD = "fixture-reg-password";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern TEMP_CREDENTIAL = Pattern.compile("id=\"temporary-credential\"[^>]*value=\"([^\"]+)\"");
    private static final byte[] VALID_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");
    private static final byte[] VALID_WEBP = Base64.getDecoder().decode(
            "UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=");
    private static final AtomicInteger PHONES = new AtomicInteger(700);

    private final List<UserAccountIdentifier> userFixtures = new ArrayList<>();
    private final List<ProductIdentifier> productFixtures = new ArrayList<>();
    private final List<String> imageFixtures = new ArrayList<>();

    @LocalServerPort int port;
    @Value("${salespoint.storage.location}") String storageLocation;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired ToolProductCatalog catalog;
    @Autowired PriceChangeRepository priceChanges;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired InventoryMetadataRepository metadata;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanFixtures() throws IOException {
        IOException cleanupFailure = null;
        try {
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
                if (path != null && !path.isBlank()) {
                    try {
                        Files.deleteIfExists(Path.of(storageLocation).resolve("products").resolve(path));
                    } catch (IOException ex) {
                        if (cleanupFailure == null) {
                            cleanupFailure = ex;
                        } else {
                            cleanupFailure.addSuppressed(ex);
                        }
                    }
                }
            }
            imageFixtures.clear();
        } finally {
            for (var uid : userFixtures) {
                transactions.executeWithoutResult(status -> {
                    jdbc.update("DELETE FROM account_profile WHERE account_id = ?", uid.toString());
                    users.get(uid).ifPresent(users::delete);
                });
            }
            userFixtures.clear();
        }
        if (cleanupFailure != null) {
            throw cleanupFailure;
        }
    }

    @Test
    void synchronizesProductLifecycleWithInventoryAlertsThresholdAndStaffVisibility() throws Exception {
        var owner = register(AccountRoles.OWNER, "Chủ Hồi Quy", false);
        var manager = register(AccountRoles.MANAGER, "Quản Lý Hồi Quy", false);
        var staff = register(AccountRoles.STAFF, "Nhân Viên Hồi Quy", false);

        try (var ownerBrowser = login(owner);
                var managerBrowser = login(manager);
                var staffBrowser = login(staff)) {

            // 1. Tạo sản phẩm mới qua PRD -> khởi tạo tồn 0, ngưỡng 5 qua InventoryStockAccess
            var sku = uniqueSku("REG-INV");
            var productName = "Máy khoan hồi quy " + sku.substring(8);
            var pid = createProductViaHttp(managerBrowser, sku, productName, "Máy khoan",
                    "Cái", "Khoan tường", "450000", "ACTIVE", "12 inch", "Công suất: 650W");

            // 2. Cảnh báo INV hiển thị Hết hàng cho MANAGER; STAFF thấy tồn 0 ở PRD/INV nhưng bị chặn view=alert
            var managerAlerts = managerBrowser.get("/inventory?view=alert&keyword=" + sku);
            assertEquals(200, managerAlerts.statusCode());
            assertTrue(managerAlerts.body().contains(productName));
            assertTrue(managerAlerts.body().contains("Hết hàng"));

            var staffInv = staffBrowser.get("/inventory?keyword=" + sku);
            assertEquals(200, staffInv.statusCode());
            assertTrue(staffInv.body().contains(productName));
            assertTrue(staffInv.body().contains("Hết hàng"));
            assertFalse(staffInv.body().contains("Thiết lập ngưỡng"));
            assertEquals(403, staffBrowser.get("/inventory?view=alert").statusCode());

            // 3. Nhập tồn lên 6 (> ngưỡng mặc định 5) -> Bình thường ở cả PRD và INV, rời danh sách cảnh báo
            transactions.executeWithoutResult(status -> {
                var item = inventory.findByProductIdentifier(pid).orElseThrow();
                inventory.save(item.increaseQuantity(Quantity.of(6)));
            });
            var prdDetailNormal = managerBrowser.get("/products/" + pid);
            assertEquals(200, prdDetailNormal.statusCode());
            assertTrue(prdDetailNormal.body().contains("Bình thường"));
            assertFalse(prdDetailNormal.body().contains("Tồn thấp"));
            assertFalse(managerBrowser.get("/inventory?view=alert&keyword=" + sku).body().contains(productName));

            // 4. Đổi ngưỡng lên 8 qua INV -> PRD phản ánh ngay Tồn thấp + ngưỡng 8, giữ nguyên SKU/giá/tồn
            var invPage = managerBrowser.get("/inventory?keyword=" + sku);
            var thresholdResp = managerBrowser.postForm("/inventory/" + pid + "/threshold",
                    Map.of("value", "8"), invPage);
            assertEquals(302, thresholdResp.statusCode());

            var prdDetailLow = managerBrowser.get("/products/" + pid);
            assertEquals(200, prdDetailLow.statusCode());
            assertTrue(prdDetailLow.body().contains("Tồn thấp"));
            assertTrue(prdDetailLow.body().contains("8 Cái"));
            assertTrue(prdDetailLow.body().contains("450.000 ₫"));
            assertTrue(managerBrowser.get("/inventory?view=alert&keyword=" + sku).body().contains(productName));

            // 5. Ngừng kinh doanh qua PRD -> ẩn với STAFF ở cả PRD/INV, rời cảnh báo, chặn đổi ngưỡng (409) theo INV-15
            var deactDialog = ownerBrowser.get("/products/" + pid + "/deactivate");
            assertEquals(302, ownerBrowser.postForm("/products/" + pid + "/deactivate", Map.of(), deactDialog).statusCode());

            assertEquals(404, staffBrowser.get("/products/" + pid).statusCode());
            assertEquals(404, staffBrowser.get("/products/" + pid + "/image").statusCode());
            assertFalse(staffBrowser.get("/products?keyword=" + sku).body().contains(productName));
            assertFalse(staffBrowser.get("/inventory?keyword=" + sku).body().contains(productName));
            assertFalse(ownerBrowser.get("/inventory?view=alert&keyword=" + sku).body().contains(productName));

            var inactiveThreshold = ownerBrowser.postForm("/inventory/" + pid + "/threshold",
                    Map.of("value", "10"), ownerBrowser.get("/inventory?keyword=" + sku));
            assertEquals(409, inactiveThreshold.statusCode());

            // 6. Kích hoạt lại qua PRD -> giữ tồn 6/ngưỡng 8, tự đánh giá lại vào cảnh báo Tồn thấp theo INV-15
            var actDialog = ownerBrowser.get("/products/" + pid + "/activate");
            assertEquals(302, ownerBrowser.postForm("/products/" + pid + "/activate", Map.of(), actDialog).statusCode());

            assertEquals(200, staffBrowser.get("/products/" + pid).statusCode());
            assertTrue(staffBrowser.get("/inventory?keyword=" + sku).body().contains(productName));
            assertTrue(ownerBrowser.get("/inventory?view=alert&keyword=" + sku).body().contains(productName));
            assertEquals(8, metadata.findById(pid).orElseThrow().getThreshold());
        }
    }

    @Test
    void enforcesRoleDowngradeAndPasswordResetRestrictionsAcrossAccPrdAndInv() throws Exception {
        var owner = register(AccountRoles.OWNER, "Chủ Phân Quyền", false);
        var target = register(AccountRoles.MANAGER, "Quản Lý Sẽ Hạ Quyền", false);
        var pid = createSeededProduct(owner, uniqueSku("REG-SEC"));

        try (var ownerBrowser = login(owner);
                var targetOldSession = login(target)) {

            // Xác nhận phiên MANAGER ban đầu truy cập hợp lệ cả PRD và INV
            assertEquals(200, targetOldSession.get("/products/new").statusCode());
            assertEquals(200, targetOldSession.get("/products/" + pid + "/price").statusCode());
            assertEquals(200, targetOldSession.get("/inventory?view=alert").statusCode());

            // 1. OWNER hạ vai trò MANAGER -> STAFF -> phiên cũ bị vô hiệu trên mọi route PRD/INV (ACC-10)
            var roleDialog = ownerBrowser.get("/account/" + target.getId() + "/role");
            assertEquals(200, roleDialog.statusCode());
            assertEquals(302, ownerBrowser.postForm("/account/" + target.getId() + "/role",
                    Map.of("role", "STAFF"), roleDialog).statusCode());

            assertRedirect("/login?expired", targetOldSession.get("/products/new"));
            assertRedirect("/login?expired", targetOldSession.get("/products/" + pid + "/price"));
            assertRedirect("/login?expired", targetOldSession.get("/inventory?view=alert"));

            // 2. Đăng nhập lại mang quyền STAFF mới: đọc được PRD/INV ACTIVE nhưng bị chặn 403 toàn bộ quyền quản trị
            try (var staffSession = login(target)) {
                assertEquals(200, staffSession.get("/products").statusCode());
                assertEquals(200, staffSession.get("/inventory").statusCode());
                assertEquals(403, staffSession.get("/products/new").statusCode());
                assertEquals(403, staffSession.get("/products/" + pid + "/edit").statusCode());
                assertEquals(403, staffSession.get("/products/" + pid + "/price").statusCode());
                assertEquals(403, staffSession.get("/inventory?view=alert").statusCode());
                assertEquals(403, staffSession.get("/account").statusCode());

                // 3. OWNER nâng lại MANAGER -> phiên STAFF cũ bị thu hồi; mở phiên MANAGER mới hợp lệ rồi đặt lại mật khẩu (ACC-14/15)
                var restoreRoleDialog = ownerBrowser.get("/account/" + target.getId() + "/role");
                assertEquals(302, ownerBrowser.postForm("/account/" + target.getId() + "/role",
                        Map.of("role", "MANAGER"), restoreRoleDialog).statusCode());
                assertRedirect("/login?expired", staffSession.get("/products"));

                try (var managerSession = login(target)) {
                    assertEquals(200, managerSession.get("/products/new").statusCode());
                    assertEquals(200, managerSession.get("/inventory?view=alert").statusCode());

                    var resetDialog = ownerBrowser.get("/account/" + target.getId() + "/reset");
                    var resetResp = ownerBrowser.postForm("/account/" + target.getId() + "/reset", Map.of(), resetDialog);
                    assertEquals(200, resetResp.statusCode());
                    var credMatcher = TEMP_CREDENTIAL.matcher(resetResp.body());
                    assertTrue(credMatcher.find(), "Phải trả mật khẩu tạm một lần sau reset");
                    String tempPassword = credMatcher.group(1);

                    // Phiên MANAGER đang hoạt động bị thu hồi ngay sau khi đặt lại mật khẩu
                    assertRedirect("/login?expired", managerSession.get("/products"));
                    assertRedirect("/login?expired", managerSession.get("/inventory?view=alert"));

                    try (var tempSession = new Browser()) {
                        assertRedirect("/", tempSession.login(target.getUsername(), tempPassword));
                        assertRedirect("/account/password?restricted", tempSession.get("/products"));
                        assertRedirect("/account/password?restricted", tempSession.get("/products/new"));
                        assertRedirect("/account/password?restricted", tempSession.get("/products/" + pid + "/price"));
                        assertRedirect("/account/password?restricted", tempSession.get("/inventory"));

                        // Sau khi đổi mật khẩu tạm thành công -> khôi phục quyền MANAGER trên PRD và INV
                        String finalPass = "NewMgrPass#2027";
                        var pwPage = tempSession.get("/account/password");
                        assertEquals(200, pwPage.statusCode());
                        assertRedirect("/?passwordChanged", tempSession.postForm("/account/password",
                                Map.of("current", tempPassword, "newPassword", finalPass, "confirmation", finalPass), pwPage));
                        assertEquals(200, tempSession.get("/products/new").statusCode());
                        assertEquals(200, tempSession.get("/products/" + pid + "/price").statusCode());
                        assertEquals(200, tempSession.get("/inventory?view=alert").statusCode());
                    }
                }
            }
        }
    }

    @Test
    void preservesPendingPriceOnProductEditAndHandlesSearchAndUploadExceptions() throws Exception {
        var manager = register(AccountRoles.MANAGER, "Quản Lý Ngoại Lệ", false);

        try (var browser = login(manager)) {
            var skuWithSpecs = uniqueSku("REG-EX1");
            var skuNoOptional = uniqueSku("REG-EX2");

            var pidWithSpecs = createProductViaHttp(browser, skuWithSpecs, "Tua vít có thông số", "Tua vít",
                    "Cái", "Vặn ốc", "85000", "ACTIVE", "150mm", "Đầu vít: PH2");
            var pidNoOptional = createProductViaHttp(browser, skuNoOptional, "Tua vít thiếu tùy chọn", "Tua vít",
                    "Cái", "Vặn ốc", "75000", "ACTIVE", "", "");

            // 1. Đặt lịch giá chờ rồi sửa thông tin sản phẩm -> phải bảo toàn SKU, giá hiện hành và giá chờ (MC §6.2)
            var priceDialog = browser.get("/products/" + pidWithSpecs + "/price");
            assertEquals(302, browser.postForm("/products/" + pidWithSpecs + "/price",
                    Map.of("price", "95000"), priceDialog).statusCode());
            assertEquals(1L, priceChanges.lastRevision(pidWithSpecs));

            var editForm = browser.get("/products/" + pidWithSpecs + "/edit");
            var editFields = new LinkedHashMap<String, String>();
            editFields.put("name", "Tua vít đã đổi tên");
            editFields.put("toolType", "Tua vít");
            editFields.put("unit", "Cái");
            editFields.put("usage", "Vặn ốc điện tử");
            editFields.put("brand", "Stanley");
            editFields.put("dimension", "150mm");
            editFields.put("description", "Cập nhật mô tả không ảnh hưởng giá chờ");
            editFields.put("specifications", "Đầu vít: PH2");
            assertEquals(302, browser.postMultipart("/products/" + pidWithSpecs + "/edit", editFields, null, editForm).statusCode());

            var detailAfterEdit = browser.get("/products/" + pidWithSpecs);
            assertEquals(200, detailAfterEdit.statusCode());
            assertTrue(detailAfterEdit.body().contains("Tua vít đã đổi tên"));
            assertTrue(detailAfterEdit.body().contains(skuWithSpecs));
            assertTrue(detailAfterEdit.body().contains("85.000 ₫"));
            assertTrue(detailAfterEdit.body().contains("95.000 ₫"));
            assertEquals(1L, priceChanges.lastRevision(pidWithSpecs));

            // 2. EX-04: sản phẩm thiếu dimension/specifications không khớp khi người dùng lọc theo tiêu chí đó
            var filterByDimension = browser.get("/products?toolType=Tua+v%C3%ADt&dimension=150mm");
            assertEquals(200, filterByDimension.statusCode());
            assertTrue(filterByDimension.body().contains(skuWithSpecs));
            assertFalse(filterByDimension.body().contains(skuNoOptional));

            var filterBySpec = browser.get("/products?toolType=Tua+v%C3%ADt&spec=PH2");
            assertEquals(200, filterBySpec.statusCode());
            assertTrue(filterBySpec.body().contains(skuWithSpecs));
            assertFalse(filterBySpec.body().contains(skuNoOptional));

            // 3. Trạng thái lọc không hợp lệ trả HTTP 400
            assertEquals(400, browser.get("/products?status=INVALID_STATE").statusCode());

            // 4. Tải ảnh WEBP bị từ chối HTTP 400, không tạo sản phẩm hay để lại tệp ảnh mồ côi
            Path productsDir = Path.of(storageLocation).resolve("products");
            long filesBefore = countFiles(productsDir);
            var createForm = browser.get("/products/new");
            var webpSku = uniqueSku("REG-WEBP");
            var webpFields = buildCreateFields(webpSku, "Sản phẩm ảnh WEBP", "Búa", "Cái",
                    "Đóng đinh", "120000", "ACTIVE", "", "");
            var webpResp = browser.postMultipart("/products", webpFields, VALID_WEBP, "sample.webp", "image/webp", createForm);
            assertEquals(400, webpResp.statusCode());
            assertTrue(catalog.findBySkuIgnoreCase(webpSku).isEmpty());
            assertEquals(filesBefore, countFiles(productsDir));

            // 5. Ảnh sản phẩm trả về header Cache-Control: no-store
            var imgResp = browser.getBytes("/products/" + pidNoOptional + "/image");
            assertEquals(200, imgResp.statusCode());
            assertTrue(imgResp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        }
    }

    private ProductIdentifier createSeededProduct(UserAccount managerAccount, String sku) throws Exception {
        try (var b = login(managerAccount)) {
            return createProductViaHttp(b, sku, "Dụng cụ kiểm quyền", "Kìm", "Cái",
                    "Cắt dây", "110000", "ACTIVE", "8 inch", "Vật liệu: Cr-V");
        }
    }

    private ProductIdentifier createProductViaHttp(Browser browser, String sku, String name, String toolType,
            String unit, String usage, String price, String status, String dimension, String specs) throws Exception {
        var form = browser.get("/products/new");
        assertEquals(200, form.statusCode());
        var fields = buildCreateFields(sku, name, toolType, unit, usage, price, status, dimension, specs);
        var resp = browser.postMultipart("/products", fields, VALID_PNG, "tool.png", "image/png", form);
        assertEquals(302, resp.statusCode());
        var product = catalog.findBySkuIgnoreCase(sku).orElseThrow();
        productFixtures.add(product.getId());
        return product.getId();
    }

    private static Map<String, String> buildCreateFields(String sku, String name, String toolType, String unit,
            String usage, String price, String status, String dimension, String specs) {
        var fields = new LinkedHashMap<String, String>();
        fields.put("sku", sku);
        fields.put("name", name);
        fields.put("toolType", toolType);
        fields.put("unit", unit);
        fields.put("usage", usage);
        fields.put("dimension", dimension);
        fields.put("specifications", specs);
        fields.put("initialPrice", price);
        fields.put("status", status);
        return fields;
    }

    private UserAccount register(Role role, String fullName, boolean mustChangePassword) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = "reg_" + role.getName().toLowerCase() + "_" + suffix;
        String phone = String.format("098%07d", PHONES.incrementAndGet());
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

    private Browser login(UserAccount account) throws Exception {
        var browser = new Browser();
        assertRedirect("/", browser.login(account.getUsername(), PASSWORD));
        return browser;
    }

    private static String uniqueSku(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static long countFiles(Path dir) throws Exception {
        if (!Files.isDirectory(dir)) {
            return 0L;
        }
        try (var stream = Files.list(dir)) {
            return stream.filter(Files::isRegularFile).count();
        }
    }

    private static void assertRedirect(String expectedPath, HttpResponse<String> response) {
        assertEquals(302, response.statusCode());
        var uri = URI.create(response.headers().firstValue("Location").orElseThrow());
        assertEquals(expectedPath, uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
    }

    private class Browser implements AutoCloseable {
        private final CookieManager cookies = new CookieManager();
        private final HttpClient client = HttpClient.newBuilder()
                .cookieHandler(cookies)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        HttpResponse<String> get(String path) throws Exception {
            return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<byte[]> getBytes(String path) throws Exception {
            return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        }

        HttpResponse<String> login(String username, String password) throws Exception {
            return postForm("/login", Map.of("username", username, "password", password), get("/login"));
        }

        HttpResponse<String> postForm(String path, Map<String, String> fields, HttpResponse<String> page)
                throws Exception {
            assertEquals(200, page.statusCode());
            var form = new LinkedHashMap<>(fields);
            form.put("_csrf", extractCsrf(page.body()));
            var body = form.entrySet().stream()
                    .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
                    .collect(Collectors.joining("&"));
            return client.send(HttpRequest.newBuilder(uri(path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> postMultipart(String path, Map<String, String> fields, byte[] imageBytes,
                HttpResponse<String> page) throws Exception {
            return postMultipart(path, fields, imageBytes, "tool.png", "image/png", page);
        }

        HttpResponse<String> postMultipart(String path, Map<String, String> fields, byte[] imageBytes,
                String fileName, String contentType, HttpResponse<String> page) throws Exception {
            assertEquals(200, page.statusCode());
            String boundary = "----ToolStoreRegBoundary" + UUID.randomUUID().toString().replace("-", "");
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
                out.write(("Content-Disposition: form-data; name=\"image\"; filename=\"" + fileName + "\"\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                out.write(("Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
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
            assertTrue(matcher.find(), "Thiếu CSRF token trong HTML");
            return matcher.group(1);
        }

        @Override
        public void close() {
            client.close();
        }
    }

    private static String enc(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    /** Cấu hình test-only cố định {@link Clock} theo giờ cửa hàng để kiểm thử giá chờ ổn định qua mốc 00:00. */
    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock regressionTestClock() {
            return Clock.fixed(FIXED_TIME, StoreTimeConfiguration.STORE_ZONE);
        }
    }
}
