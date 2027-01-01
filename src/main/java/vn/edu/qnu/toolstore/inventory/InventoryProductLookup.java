package vn.edu.qnu.toolstore.inventory;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.salespointframework.catalog.Product.ProductIdentifier;

/**
 * Giao diện đọc Catalog do INV yêu cầu và PRD triển khai.
 * Chỉ trả định danh, SKU, tên và trạng thái kinh doanh; không trả Entity hoặc giá.
 * INV chịu trách nhiệm kiểm tra quyền và phạm vi dữ liệu trước khi trả cho người dùng.
 */
public interface InventoryProductLookup {

    List<ProductInfo> listProducts();

    Optional<ProductInfo> findProduct(ProductIdentifier pid);

    /** Khóa sản phẩm và đọc trạng thái mới nhất trong Transaction của bên gọi. */
    Optional<ProductInfo> lockProduct(ProductIdentifier pid);

    record ProductInfo(ProductIdentifier id, String sku, String name, boolean active) {
        public ProductInfo {
            Objects.requireNonNull(id);
            Objects.requireNonNull(sku);
            Objects.requireNonNull(name);
        }
    }
}
