package vn.edu.qnu.toolstore.cart.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.stereotype.Component;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductStatus;

/** MC-CART-03: đọc catalog và tồn cho giỏ đã xác thực, không ghi dữ liệu. */
@Component
class CartInspection {

    private final ProductCatalogService catalog;
    private final InventoryStockAccess stock;
    private final CartProjection projection = new CartProjection();

    CartInspection(ProductCatalogService catalog, InventoryStockAccess stock) {
        this.catalog = catalog;
        this.stock = stock;
    }

    // Caller phải xác thực chủ giỏ và cung cấp một Instant dùng chung cho toàn bộ dòng.
    // heldPrices chỉ lấy từ snapshot OPEN hợp lệ phía server, không nhận từ request.
    CartView inspect(StaffCart cart, Instant asOf, Map<ProductIdentifier, Long> heldPrices) {
        Objects.requireNonNull(cart);
        Objects.requireNonNull(asOf);
        Objects.requireNonNull(heldPrices);
        var ids = cart.lines().stream().map(line -> line.getProductId()).collect(Collectors.toSet());
        if (!heldPrices.isEmpty() && (!heldPrices.keySet().equals(ids)
                || heldPrices.values().stream().anyMatch(price -> price == null || price <= 0))) {
            throw new IllegalArgumentException("Snapshot giá không khớp giỏ");
        }
        var lines = new ArrayList<CartLineView>();
        for (var line : cart.lines()) {
            var pid = line.getProductId();
            var product = catalog.getSaleProduct(pid, asOf);
            if (!pid.equals(product.productId()) || !asOf.equals(product.asOf())) {
                throw new IllegalStateException("Thông tin danh mục không khớp yêu cầu");
            }
            // Không yêu cầu ngưỡng cảnh báo và thời điểm cập nhật dành cho quản lý.
            var available = stock.readStock(pid, product.sku(), product.name(), false);
            long price = heldPrices.getOrDefault(pid, product.unitPriceVnd());
            lines.add(projection.inspectLine(line, product.sku(), product.name(), price,
                    product.status() == ProductStatus.ACTIVE, available.quantity()));
        }
        return new CartView(cart.getCartId(), cart.getVersion(), asOf, lines,
                projection.totalVnd(lines), projection.eligible(lines));
    }
}
