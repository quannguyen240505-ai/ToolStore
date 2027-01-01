package vn.edu.qnu.toolstore.cart.service;

import org.springframework.modulith.NamedInterface;
import java.util.List;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;

// DTO hiển thị, không phải bản ghi tồn hoặc bản sao ProductSnapshot của PRD.
@NamedInterface(name = "service", propagate = false)
public record CartLineView(ProductIdentifier productId, String sku, String productName,
                           int quantity, long lastSeenUnitPriceVnd, long unitPriceVnd,
                           int availableQuantity, List<Issue> issues) {

    public CartLineView {
        Objects.requireNonNull(productId);
        if (sku == null || sku.isBlank() || productName == null || productName.isBlank()
                || quantity <= 0 || unitPriceVnd <= 0 || lastSeenUnitPriceVnd <= 0
                || availableQuantity < 0) {
            throw new IllegalArgumentException("Dữ liệu hiển thị dòng giỏ không hợp lệ");
        }
        issues = List.copyOf(issues);
        // Kiểm overflow ngay khi tạo DTO; không trả giá/tổng sai sang giao diện.
        Math.multiplyExact(unitPriceVnd, quantity);
    }

    public long lineTotalVnd() {
        return Math.multiplyExact(unitPriceVnd, quantity);
    }

    public boolean priceChanged() {
        return unitPriceVnd != lastSeenUnitPriceVnd;
    }

    @NamedInterface(name = "service", propagate = false)
    public enum Issue {
        NOT_FOR_SALE, OUT_OF_STOCK, INSUFFICIENT_STOCK
    }
}

