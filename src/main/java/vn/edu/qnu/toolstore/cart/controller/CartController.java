package vn.edu.qnu.toolstore.cart.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.cart.service.CartCommand;
import vn.edu.qnu.toolstore.cart.service.CartService;
import vn.edu.qnu.toolstore.cart.service.CartView;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductStatus;

/** Chuyển yêu cầu HTTP sang MC-CART-01/02; không ghi trực tiếp vào Entity hoặc Repository. */
@Controller
@RequestMapping("/cart")
public class CartController {
    private final AccountAccessService access;
    private final CartService carts;
    private final InventoryProductLookup lookup;
    private final ProductCatalogService catalog;
    private final InventoryStockAccess stock;

    CartController(AccountAccessService access, CartService carts, InventoryProductLookup lookup,
            ProductCatalogService catalog, InventoryStockAccess stock) {
        this.access = access;
        this.carts = carts;
        this.lookup = lookup;
        this.catalog = catalog;
        this.stock = stock;
    }

    @GetMapping
    String view(@RequestParam(defaultValue = "") String keyword, Model model, HttpServletResponse response) {
        var ctx = access.requireRole(AccountRoles.STAFF);
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("role", ctx.role().getName());
        model.addAttribute("userName", ctx.fullName());
        model.addAttribute("links", Map.of("cart", "/cart", "products", "/products", "inventory", "/inventory"));
        model.addAttribute("keyword", keyword);
        model.addAttribute("live", true);
        model.addAttribute("requestIds", new RequestIds());
        try {
            CartView current = carts.view(ctx);
            // Preview đến từ flash server; start vẫn kiểm lại từng dòng dưới khóa.
            CartView displayed = model.getAttribute("previewCart") instanceof CartView preview
                    && current.cartId().equals(preview.cartId()) && !current.open() && !current.processing()
                    ? preview : current;
            if (displayed == current) model.addAttribute("previewId", null);
            model.addAttribute("cartLines", displayed.lines());
            model.addAttribute("totalVnd", displayed.totalVnd());
            model.addAttribute("version", displayed.version());
            model.addAttribute("eligible", displayed.eligible());
            model.addAttribute("frozen", current.open() || current.processing());
            model.addAttribute("processing", current.processing());
            model.addAttribute("hasIssues", displayed.lines().stream().anyMatch(line ->
                    line.priceChanged() || !line.issues().isEmpty()));
            model.addAttribute("readError", false);
            var search = keyword.strip().toLowerCase(java.util.Locale.ROOT);
            // Chỉ đọc identity; giá và trạng thái vẫn đến từ ProductCatalogService.
            var rows = lookup.listProducts().stream().filter(InventoryProductLookup.ProductInfo::active)
                    .filter(p -> p.sku().toLowerCase(java.util.Locale.ROOT).contains(search)
                            || p.name().toLowerCase(java.util.Locale.ROOT).contains(search))
                    .sorted(Comparator.comparing(InventoryProductLookup.ProductInfo::sku))
                    .map(p -> catalog.getSaleProduct(p.id(), current.asOf()))
                    .filter(p -> p.status() == ProductStatus.ACTIVE)
                    .map(p -> new ProductRow(p.productId().toString(), p.sku(), p.name(), p.unitPriceVnd(),
                            stock.readStock(p.productId(), p.sku(), p.name(), false).quantity()))
                    .toList();
            model.addAttribute("products", rows);
        } catch (AccessDeniedException ex) {
            throw ex;
        } catch (DataAccessException | TransactionException | IllegalStateException
                | java.util.NoSuchElementException | vn.edu.qnu.toolstore.product.ProductNotFoundException | ArithmeticException ex) {
            response.setStatus(503);
            model.addAttribute("problem", "Không thể truy xuất giỏ hàng hoặc danh mục. Vui lòng thử lại.");
            model.addAttribute("noticeKind", "danger");
            model.addAttribute("readError", true);
            model.addAttribute("cartLines", List.of());
            model.addAttribute("products", List.of());
            model.addAttribute("version", 0L);
            model.addAttribute("totalVnd", 0L);
            model.addAttribute("eligible", false);
            model.addAttribute("hasIssues", false);
            model.addAttribute("frozen", true);
            model.addAttribute("processing", false);
            model.addAttribute("previewId", null);
        }
        return "cart/index";
    }

    @PostMapping("/mutate")
    String mutate(@RequestParam String requestId, @RequestParam String version,
            @RequestParam String action, @RequestParam(required = false) String productId,
            @RequestParam(required = false) String quantity, RedirectAttributes redirect) {
        var ctx = access.requireRole(AccountRoles.STAFF);
        try {
            carts.mutate(ctx, command(requestId, version, action, productId, quantity));
            redirect.addFlashAttribute("problem", "Đã lưu thay đổi giỏ hàng.");
            redirect.addFlashAttribute("noticeKind", "success");
        } catch (AccessDeniedException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            error(redirect, "Số lượng hoặc dữ liệu thao tác không hợp lệ. Vui lòng kiểm tra lại.");
        } catch (DataAccessException | TransactionException ex) {
            error(redirect, "Không thể lưu giỏ hàng. Dữ liệu đã lưu được giữ nguyên.");
        } catch (RuntimeException ex) {
            // Không đưa thông tin kỹ thuật từ exception vào HTML.
            error(redirect, "Không thể thực hiện thao tác. Giỏ có thể đã thay đổi, không đủ tồn hoặc đang thanh toán.");
        }
        return "redirect:/cart";
    }

    static CartCommand command(String requestId, String version, String action, String productId, String quantity) {
        var type = CartCommand.Action.valueOf(action);
        if (!version.matches("[0-9]{1,19}")) throw new IllegalArgumentException("Phiên bản giỏ không hợp lệ");
        Integer amount = null;
        if (quantity != null && !quantity.isBlank()) {
            if (!quantity.strip().matches("[0-9]{1,10}")) throw new IllegalArgumentException("Số lượng không hợp lệ");
            amount = Integer.valueOf(quantity.strip());
        }
        return new CartCommand(UUID.fromString(requestId), Long.parseLong(version), type,
                productId == null || productId.isBlank() ? null : ProductIdentifier.of(productId), amount);
    }

    private static void error(RedirectAttributes redirect, String message) {
        redirect.addFlashAttribute("problem", message);
        redirect.addFlashAttribute("noticeKind", "danger");
    }

    public record ProductRow(String id, String sku, String name, long unitPriceVnd, int availableQuantity) { }

    /** Mỗi form phát khóa riêng; khi browser gửi lại cùng form, khóa cũ được giữ nguyên. */
    public static final class RequestIds {
        public UUID next() { return UUID.randomUUID(); }
    }
}
