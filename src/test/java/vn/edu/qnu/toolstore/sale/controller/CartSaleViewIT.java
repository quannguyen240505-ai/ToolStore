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
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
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
    void renderedViewsCoverCartPaymentAndResultWithoutOpeningBusinessRoutes() throws Exception {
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
            var failure = render(browser, "cart-error");
            assertTrue(failure.contains("Không thể tải giỏ hàng"));
            assertFalse(failure.contains("325.000 ₫"));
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
            // Các template chưa được nối route nghiệp vụ, không mở SecurityConfig tạm.
            assertEquals(403, browser.get("/cart").statusCode());
            assertEquals(403, browser.get("/sale/checkout").statusCode());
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
                            if (scenario.startsWith("cart")) {
                                boolean warning = "cart-warning".equals(scenario);
                                boolean readError = "cart-error".equals(scenario);
                                boolean empty = readError || "cart-empty".equals(scenario);
                                mv.setViewName("cart/index");
                                mv.addObject("keyword", "");
                                mv.addObject("problem", readError ? "Không thể truy xuất giỏ." : "");
                                mv.addObject("readError", readError);
                                mv.addObject("hasIssues", warning);
                                mv.addObject("frozen", false);
                                mv.addObject("eligible", !warning && !empty);
                                mv.addObject("products", List.of(
                                        Map.of("name", "Kìm điện 8 inch", "sku", "SP-002", "unitPriceVnd", 120_000L, "availableQuantity", 3),
                                        Map.of("name", "Búa thép 500g", "sku", "SP-001", "unitPriceVnd", 85_000L, "availableQuantity", 32),
                                        Map.of("name", "Dao rọc giấy", "sku", "SP-007", "unitPriceVnd", 35_000L, "availableQuantity", 14),
                                        Map.of("name", "Mỏ lết 10 inch", "sku", "SP-004", "unitPriceVnd", 145_000L, "availableQuantity", 18),
                                        Map.of("name", "Tua vít 2 đầu", "sku", "SP-003", "unitPriceVnd", 42_000L, "availableQuantity", 0)));
                                mv.addObject("cartLines", empty ? List.of() : List.of(
                                        new CartLineView(P1, "SP-002", "Kìm điện 8 inch", 2, warning ? 100_000L : 120_000L,
                                                120_000, warning ? 1 : 3, warning ? List.of(CartLineView.Issue.NOT_FOR_SALE,
                                                        CartLineView.Issue.INSUFFICIENT_STOCK) : List.of()),
                                        new CartLineView(P2, "SP-001", "Búa thép 500g", 1, 85_000, 85_000, 32, List.of())));
                                mv.addObject("totalVnd", empty ? 0L : 325_000L);
                            } else if (scenario.startsWith("cash") || scenario.startsWith("transfer") || "choose".equals(scenario)) {
                                boolean cash = scenario.startsWith("cash");
                                boolean transfer = scenario.startsWith("transfer");
                                boolean shortage = "cash-short".equals(scenario);
                                boolean invalid = "cash-invalid".equals(scenario);
                                mv.setViewName("sale/checkout");
                                mv.addObject("isCash", cash);
                                mv.addObject("isTransfer", transfer);
                                mv.addObject("cashInput", invalid ? "-1" : shortage ? "300000" : "400000");
                                mv.addObject("productNames", Map.of(P1.toString(), "Kìm điện 8 inch",
                                        P2.toString(), "Búa thép 500g"));
                                mv.addObject("itemCount", 3);
                                mv.addObject("checkout", new CheckoutView(ATTEMPT, CheckoutState.OPEN,
                                        Instant.parse("2026-12-31T16:59:59Z"), LINES, 325_000,
                                        cash ? PaymentKind.CASH : transfer ? PaymentKind.BANK_TRANSFER : null,
                                        "cash-ok".equals(scenario) ? PaymentInfo.cash(400_000, 75_000)
                                                : "transfer-ok".equals(scenario) ? PaymentInfo.transfer("MO-PHONG-01") : null,
                                        shortage ? "Số tiền khách đưa chưa đủ." : invalid ? "Nhập số tiền nguyên VND không âm hợp lệ." : null,
                                        shortage ? 25_000L : null));
                            } else {
                                mv.setViewName("sale/result");
                                mv.addObject("totalVnd", 325_000L);
                                mv.addObject("payment", "completed".equals(scenario) ? PaymentInfo.cash(400_000, 75_000)
                                        : "completed-transfer".equals(scenario) ? PaymentInfo.transfer("MO-PHONG-01") : null);
                                mv.addObject("result", switch (scenario) {
                                    case "completed", "completed-transfer" -> SaleResult.completed(ATTEMPT,
                                            new Order(org.salespointframework.useraccount.UserAccount.UserAccountIdentifier.of("fixture")).getId(),
                                            "DH-TEST0001");
                                    case "failed" -> SaleResult.failed(ATTEMPT, "Không đủ tồn kho.");
                                    case "ended" -> SaleResult.status(ATTEMPT, CheckoutState.ENDED);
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
