package vn.edu.qnu.toolstore.sale.service;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductSnapshot;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;

/** MC-SALE-08: khóa sản phẩm rồi tồn kho, kiểm chứng snapshot trước ghi đơn. */
@Component
class SaleStockGuard {

    private final ProductCatalogService catalog;
    private final InventoryStockAccess stock;

    SaleStockGuard(ProductCatalogService catalog, InventoryStockAccess stock) {
        this.catalog = catalog;
        this.stock = stock;
    }

    // Caller đang giữ khóa tài khoản, giỏ và lượt PROCESSING trong T2.
    // Không trừ tồn hoặc cập nhật metadata tại bước kiểm tra.
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ProductSnapshot> lockAndValidate(List<CheckoutLine> lines, Instant confirmedAt) {
        Objects.requireNonNull(confirmedAt);
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("Snapshot thanh toán rỗng");
        }
        Map<ProductIdentifier, CheckoutLine> byId = new LinkedHashMap<>();
        for (var line : lines) {
            if (byId.putIfAbsent(line.getProductId(), line) != null) {
                throw new IllegalArgumentException("Snapshot trùng sản phẩm");
            }
        }
        var ids = byId.keySet().stream().sorted(Comparator.comparing(ProductIdentifier::toString)).toList();
        catalog.lockProducts(ids);
        var products = ids.stream().map(id -> {
            var snapshot = catalog.getSaleProduct(id, confirmedAt);
            var line = byId.get(id);
            // Giá dùng thời điểm đã xác nhận; trạng thái kinh doanh phải còn hợp lệ.
            if (!id.equals(snapshot.productId()) || !confirmedAt.equals(snapshot.asOf())
                    || !line.getSku().equals(snapshot.sku())
                    || snapshot.status() != ProductStatus.ACTIVE
                    || line.getUnitPriceVnd() != snapshot.unitPriceVnd()) {
                throw new IllegalStateException("Sản phẩm hoặc giá đã xác nhận không hợp lệ: " + id);
            }
            return snapshot;
        }).toList();

        var quantities = stock.lockForSale(ids);
        if (quantities == null || !quantities.keySet().equals(byId.keySet())) {
            throw new IllegalStateException("Kết quả khóa tồn kho không đầy đủ");
        }
        for (var id : ids) {
            Integer available = quantities.get(id);
            if (available == null || available < 0) {
                throw new IllegalStateException("Dữ liệu tồn kho không hợp lệ: " + id);
            }
            if (available < byId.get(id).getQuantity()) {
                throw new IllegalStateException("Không đủ tồn kho: " + id);
            }
        }
        return products;
    }
}
