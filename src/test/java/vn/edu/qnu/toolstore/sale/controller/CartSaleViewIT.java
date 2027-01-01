package vn.edu.qnu.toolstore.sale.controller;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.order.Order;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vn.edu.qnu.toolstore.account.domain.AccountProfileFixtures;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.cart.service.CartLineView;
import vn.edu.qnu.toolstore.cart.support.CartSaleBrowser;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.CheckoutView;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.sale.domain.SaleResult;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import({TestDatabaseGuard.class, CartSaleViewIT.ViewProbe.class})
class CartSaleViewIT {

    static final String HEADER = "X-Test-Cart-Sale-View";
    private static final ProductIdentifier P1 = ProductIdentifier.of("fixture-tool-1");
    private static final ProductIdentifier P2 = ProductIdentifier.of("fixture-tool-2");
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final String PASSWORD = "local-view-fixture";
    private static final List<CheckoutLine> LINES = List.of(
            new CheckoutLine(P1, "SP-002", 2, 120_000),
            new CheckoutLine(P2, "SP-001", 1, 85_000));

    @LocalServerPort int port;
    @Autowired UserAccountManagement users;
    @Autowired AccountProfileRepository profiles;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;

    @Test
    void renderedViewsCoverCartPaymentAndResultWithProductionForms() throws Exception {
        String unique = UUID.randomUUID().toString();
        var account = transactions.execute(tx -> {
            var user = users.create("view-" + unique, UnencryptedPassword.of(PASSWORD),
                    unique + "@fixture.test", AccountRoles.STAFF);
            profiles.save(AccountProfileFixtures.profile(user, unique, false));
            return user;
        });
        try (var browser = new CartSaleBrowser(port)) {
            browser.login(account.getUsername(), PASSWORD);
            var normal = render(browser, "cart");
            assertTrue(normal.contains("Bán hàng tại quầy"));
            assertTrue(normal.contains("325.000 ₫"));
            assertTrue(normal.contains("id=\"cart-remove-0\""));
            assertTrue(normal.contains("id=\"cart-remove-1\""));
            assertTrue(normal.contains("id=\"cart-clear\""));
            assertTrue(normal.contains("id=\"sale-total\""));
            assertTrue(normal.contains("Hết hàng"));
            var warning = render(browser, "cart-warning");
            assertTrue(warning.contains("Ngừng kinh doanh"));
            assertTrue(warning.contains("Không đủ tồn kho"));
            assertTrue(warning.contains("Đổi giá:"));
            assertTrue(render(browser, "cart-empty").contains("Giỏ hàng đang trống"));
            assertTrue(render(browser, "cart-added").contains("445.000 ₫"));
            assertTrue(render(browser, "cart-removed").contains("85.000 ₫"));
            var emptySearch = render(browser, "cart-search-empty");
            assertTrue(emptySearch.contains("Không tìm thấy sản phẩm"));
            assertTrue(emptySearch.contains("325.000 ₫"));
            assertFalse(emptySearch.contains("Giỏ hàng đang trống"));
            var priceOnly = render(browser, "cart-price-only");
            assertTrue(priceOnly.contains("Đổi giá:"));
            assertTrue(priceOnly.contains("355.000 ₫"));
            assertFalse(priceOnly.contains("Không đủ tồn kho"));
            assertFalse(priceOnly.contains("Ngừng kinh doanh"));
            var quantityError = render(browser, "cart-quantity-error");
            assertTrue(quantityError.contains("Số lượng phải là số nguyên dương"));
            assertTrue(quantityError.contains("325.000 ₫"));
            var saveError = render(browser, "cart-save-error");
            assertTrue(saveError.contains("Không thể lưu giỏ hàng"));
            assertTrue(saveError.contains("325.000 ₫"));
            assertFalse(saveError.contains("<script>fixture</script>"));
            assertTrue(saveError.contains("&lt;script&gt;fixture&lt;/script&gt;"));
            var frozen = render(browser, "cart-frozen");
            assertTrue(frozen.contains("Không thể sửa giỏ lúc này"));
            assertTrue(frozen.contains("Kiểm tra kết quả lượt đang xử lý"));
            assertTrue(frozen.matches("(?s).*<button[^>]*data-bs-target=\"#sale-total\"[^>]*disabled[^>]*>Tiếp tục thanh toán</button>.*"));
            assertTrue(render(browser, "cart-after-sale").contains("Giỏ hàng đang trống"));
            var failure = render(browser, "cart-error");
            assertTrue(failure.contains("Không thể tải giỏ hàng"));
            assertFalse(failure.contains("325.000 ₫"));
            var cashEmpty = render(browser, "cash-empty");
            assertTrue(cashEmpty.contains("Tiền khách đưa (VND)"));
            assertFalse(cashEmpty.contains("Còn thiếu"));
            assertFalse(cashEmpty.contains("75.000 ₫"));
            var cash = render(browser, "cash-short");
            assertTrue(cash.contains("Còn thiếu 25.000 ₫"));
            assertTrue(cash.contains("325.000 ₫"));
            assertTrue(cash.contains("id=\"sale-end\""));
            assertTrue(cash.contains("aria-invalid=\"true\""));
            assertTrue(render(browser, "cash-ok").contains("75.000 ₫"));
            assertTrue(render(browser, "choose").contains("Chọn phương thức để nhập thông tin thanh toán."));
            var waiting = render(browser, "transfer");
            assertTrue(waiting.contains("không kết nối ngân hàng thật"));
            assertFalse(waiting.contains("Giao dịch mô phỏng thành công"));
            assertTrue(render(browser, "transfer-ok").contains("MO-PHONG-01"));
            assertTrue(render(browser, "cash-invalid").contains("Nhập số tiền nguyên VND không âm hợp lệ."));
            var processing = render(browser, "processing");
            assertTrue(processing.contains("Đang xác định kết quả giao dịch"));
            assertFalse(processing.contains("Xác nhận bán hàng"));
            assertFalse(processing.contains("Bán hàng thành công"));
            var failed = render(browser, "failed");
            assertTrue(failed.contains("Giỏ hàng được giữ nguyên"));
            assertFalse(failed.contains("Bán hàng thành công"));
            var completed = render(browser, "completed");
            assertTrue(completed.contains("DH-TEST0001"));
            assertTrue(completed.contains("75.000 ₫"));
            assertTrue(render(browser, "completed-transfer").contains("MO-PHONG-01"));
            assertTrue(render(browser, "ended").contains("Lượt thanh toán đã kết thúc"));
            var transferFailed = render(browser, "bank-failed");
            assertTrue(transferFailed.contains("Chuyển khoản mô phỏng thất bại."));
            assertTrue(transferFailed.contains("Giỏ hàng được giữ nguyên"));
            assertFalse(transferFailed.contains("Đã ghi nhận đơn hàng"));
            var wrongTransfer = render(browser, "bank-wrong");
            assertTrue(wrongTransfer.contains("Số tiền chuyển khoản không khớp tổng thanh toán."));
            assertTrue(wrongTransfer.contains("kiểm tra giá hiện hành"));
            assertFalse(wrongTransfer.contains("Đã ghi nhận đơn hàng"));
            // Kiểm chứng HTML form bằng model fixture; luồng HTTP thật được kiểm riêng.
            var liveCart = render(browser, "cart-live");
            assertTrue(liveCart.contains("action=\"/cart/mutate\""));
            assertTrue(liveCart.contains("action=\"/sale/prepare\""));
            assertTrue(liveCart.contains("action=\"/sale/start\""));
            assertTrue(liveCart.contains("name=\"requestId\""));
            assertTrue(liveCart.contains("name=\"_csrf\""));
            assertFalse(liveCart.contains("name=\"totalVnd\""));
            assertFalse(liveCart.contains("name=\"ownerId\""));
            var liveCash = render(browser, "cash-live");
            assertTrue(liveCash.contains("action=\"/sale/cash\""));
            assertTrue(liveCash.contains("action=\"/sale/confirm\""));
            assertTrue(liveCash.contains("name=\"cashText\""));
            assertTrue(liveCash.contains("name=\"_csrf\""));
            assertFalse(liveCash.contains("name=\"securityVersion\""));
            // STAFF có quyền route checkout, nhưng thiếu định danh thì bị từ chối validation.
            assertEquals(400, browser.get("/sale/checkout").statusCode());
            assertEquals(403, browser.get("/sale/not-exposed").statusCode());
        } finally {
            transactions.executeWithoutResult(tx -> {
                jdbc.update("DELETE FROM account_profile WHERE account_id = ?", account.getId().toString());
                users.get(account.getId()).ifPresent(users::delete);
            });
        }
    }

    private String render(CartSaleBrowser browser, String scenario) throws Exception {
        var response = browser.probe(HEADER, scenario);
        assertEquals(200, response.statusCode(), scenario);
        var html = response.body();
        assertTrue(html.contains("/css/app.css"), scenario);
        assertFalse(html.contains("th:replace="), scenario);
        // Evidence HTML chỉ chứa dữ liệu fixture; loại bỏ trường CSRF trước khi lưu.
        String sanitized = html.replaceAll("(?i)<input[^>]*name=\"_csrf\"[^>]*>", "");
        assertFalse(sanitized.contains("name=\"_csrf\""));
        Path evidence = Path.of("target/failsafe-reports", "cart-sale-view-" + scenario + ".html");
        Files.createDirectories(evidence.getParent());
        Files.writeString(evidence, sanitized);
        return html;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ViewProbe {
        @Bean
        WebMvcConfigurer cartSaleViewProbe() {
            return new WebMvcConfigurer() {
                @Override
                public void addInterceptors(InterceptorRegistry registry) {
                    registry.addInterceptor(new HandlerInterceptor() {
                        @Override
                        public void postHandle(HttpServletRequest request, HttpServletResponse response,
                                Object handler, ModelAndView mv) {
                            String scenario = request.getHeader(HEADER);
                            if (scenario == null || mv == null) return;
                            mv.addObject("role", "STAFF");
                            mv.addObject("userName", "Nhân viên kiểm thử");
                            mv.addObject("links", Map.of("products", "/products"));
                            boolean live = scenario.endsWith("-live");
                            if (live) {
                                mv.addObject("live", true);
                                mv.addObject("requestIds", new vn.edu.qnu.toolstore.cart.controller.CartController.RequestIds());
                                mv.addObject("version", 7L);
                                mv.addObject("previewId", UUID.randomUUID());
                                mv.addObject("previewPageId", UUID.randomUUID());
                                mv.addObject("pageId", UUID.randomUUID());
                            }
                            if (scenario.startsWith("cart")) {
                                boolean warning = "cart-warning".equals(scenario);
                                boolean priceOnly = "cart-price-only".equals(scenario);
                                boolean readError = "cart-error".equals(scenario);
                                boolean frozen = "cart-frozen".equals(scenario);
                                boolean empty = readError || List.of("cart-empty", "cart-after-sale").contains(scenario);
                                boolean searchEmpty = "cart-search-empty".equals(scenario);
                                boolean added = "cart-added".equals(scenario);
                                boolean removed = "cart-removed".equals(scenario);
                                long price = priceOnly ? 135_000L : 120_000L;
                                mv.setViewName("cart/index");
                                mv.addObject("keyword", searchEmpty ? "ZZ-999" : "");
                                mv.addObject("problem", switch (scenario) {
                                    case "cart-error" -> "Không thể truy xuất giỏ.";
                                    case "cart-added" -> "Thêm sản phẩm thành công.";
                                    case "cart-removed" -> "Xóa sản phẩm thành công.";
                                    case "cart-quantity-error" -> "Số lượng phải là số nguyên dương.";
                                    case "cart-save-error" -> "Không thể lưu giỏ hàng. <script>fixture</script>";
                                    default -> "";
                                });
                                mv.addObject("noticeKind", added || removed ? "success" : "danger");
                                mv.addObject("readError", readError);
                                mv.addObject("hasIssues", warning || priceOnly);
                                mv.addObject("frozen", frozen);
                                mv.addObject("processing", frozen);
                                mv.addObject("eligible", !warning && !empty);
                                mv.addObject("products", searchEmpty ? List.of() : List.of(
                                        Map.of("name", "Kìm điện 8 inch", "sku", "SP-002", "unitPriceVnd", price, "availableQuantity", 3),
                                        Map.of("name", "Búa thép 500g", "sku", "SP-001", "unitPriceVnd", 85_000L, "availableQuantity", 32),
                                        Map.of("name", "Dao rọc giấy", "sku", "SP-007", "unitPriceVnd", 35_000L, "availableQuantity", 14),
                                        Map.of("name", "Mỏ lết 10 inch", "sku", "SP-004", "unitPriceVnd", 145_000L, "availableQuantity", 18),
                                        Map.of("name", "Tua vít 2 đầu", "sku", "SP-003", "unitPriceVnd", 42_000L, "availableQuantity", 0)));
                                if (live) mv.addObject("products", List.of(
                                        new vn.edu.qnu.toolstore.cart.controller.CartController.ProductRow(
                                                P1.toString(), "SP-002", "Kìm điện 8 inch", price, 3)));
                                var second = new CartLineView(P2, "SP-001", "Búa thép 500g", 1, 85_000, 85_000, 32, List.of());
                                List<CartLineView> cartLines = empty ? List.of() : removed ? List.of(second) : List.of(
                                        new CartLineView(P1, "SP-002", "Kìm điện 8 inch", added ? 3 : 2,
                                                warning ? 100_000L : 120_000L, price, warning ? 1 : 3,
                                                warning ? List.of(CartLineView.Issue.NOT_FOR_SALE,
                                                        CartLineView.Issue.INSUFFICIENT_STOCK) : List.of()), second);
                                mv.addObject("cartLines", cartLines);
                                mv.addObject("totalVnd", cartLines.stream().mapToLong(CartLineView::lineTotalVnd).sum());
                            } else if (scenario.startsWith("cash") || scenario.startsWith("transfer") || "choose".equals(scenario)) {
                                boolean cash = scenario.startsWith("cash");
                                boolean transfer = scenario.startsWith("transfer");
                                boolean shortage = "cash-short".equals(scenario);
                                boolean invalid = "cash-invalid".equals(scenario);
                                mv.setViewName("sale/checkout");
                                mv.addObject("isCash", cash);
                                mv.addObject("isTransfer", transfer);
                                mv.addObject("cashInput", invalid ? "12.5" : shortage ? "300000" : "cash-empty".equals(scenario) ? "" : "400000");
                                mv.addObject("productNames", Map.of(P1.toString(), "Kìm điện 8 inch",
                                        P2.toString(), "Búa thép 500g"));
                                mv.addObject("itemCount", 3);
                                mv.addObject("checkout", new CheckoutView(ATTEMPT, CheckoutState.OPEN,
                                        Instant.parse("2026-12-31T16:59:59Z"), LINES, 325_000,
                                        cash ? PaymentKind.CASH : transfer ? PaymentKind.BANK_TRANSFER : null,
                                        ("cash-ok".equals(scenario) || "cash-live".equals(scenario)) ? PaymentInfo.cash(400_000, 75_000)
                                                : "transfer-ok".equals(scenario) ? PaymentInfo.transfer("MO-PHONG-01") : null,
                                        shortage ? "Số tiền khách đưa chưa đủ." : invalid ? "Nhập số tiền nguyên VND không âm hợp lệ." : null,
                                        shortage ? 25_000L : null));
                            } else {
                                mv.setViewName("sale/result");
                                mv.addObject("totalVnd", 325_000L);
                                mv.addObject("endReason", switch (scenario) {
                                    case "bank-failed" -> "Chuyển khoản mô phỏng thất bại.";
                                    case "bank-wrong" -> "Số tiền chuyển khoản không khớp tổng thanh toán.";
                                    default -> null;
                                });
                                mv.addObject("payment", "completed".equals(scenario) ? PaymentInfo.cash(400_000, 75_000)
                                        : "completed-transfer".equals(scenario) ? PaymentInfo.transfer("MO-PHONG-01") : null);
                                mv.addObject("result", switch (scenario) {
                                    case "completed", "completed-transfer" -> SaleResult.completed(ATTEMPT,
                                            new Order(org.salespointframework.useraccount.UserAccount.UserAccountIdentifier.of("fixture")).getId(),
                                            "DH-TEST0001");
                                    case "failed" -> SaleResult.failed(ATTEMPT, "Không đủ tồn kho.");
                                    case "ended", "bank-failed", "bank-wrong" -> SaleResult.status(ATTEMPT, CheckoutState.ENDED);
                                    default -> SaleResult.status(ATTEMPT, CheckoutState.PROCESSING);
                                });
                            }
                        }
                    }).addPathPatterns("/account/password");
                }
            };
        }
    }
}
